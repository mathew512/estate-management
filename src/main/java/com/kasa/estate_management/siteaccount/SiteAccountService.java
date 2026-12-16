package com.kasa.estate_management.siteaccount;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Visitor accounts for the public website. Nothing here touches the staff and tenant users. */
@Service
public class SiteAccountService {

    public record Account(UUID id, String fullName, String email, String phoneNumber) {}

    public record Session(String token, Account account) {}

    private record Row(Account account, String hash) {}

    private static final String TAKEN = "An account with this email already exists. Sign in instead.";
    private static final String INVALID = "Invalid email or password";
    private static final Duration LIFETIME = Duration.ofDays(30);
    private static final int MAX_SESSIONS = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final String dummyHash;

    public SiteAccountService(DataSource dataSource, PasswordEncoder encoder) {
        this.jdbc = JdbcClient.create(dataSource);
        this.encoder = encoder;
        // Checked against when the email is unknown, so an unknown email takes as long to refuse as a wrong password.
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    @Transactional
    public Session register(String fullName, String email, String phone, String password) {
        if (!usable(password) || password.length() < 8) {
            throw new IllegalArgumentException("The password must be 8 to 64 characters");
        }
        String mail = normalizeEmail(email);
        Long existing = jdbc.sql("SELECT count(*) FROM site_accounts WHERE lower(email) = :e")
            .param("e", mail).query(Long.class).single();
        if (existing != null && existing > 0) {
            throw new IllegalArgumentException(TAKEN);
        }

        UUID id;
        try {
            id = jdbc.sql("INSERT INTO site_accounts (full_name, email, phone_number, password_hash)"
                    + " VALUES (:name, :email, :phone, :hash) RETURNING id")
                .param("name", clean(fullName))
                .param("email", mail)
                .param("phone", clean(phone))
                .param("hash", encoder.encode(password))
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .single();
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException(TAKEN);
        }
        Account account = new Account(id, clean(fullName), mail, clean(phone));
        return new Session(newSession(id), account);
    }

    @Transactional
    public Session login(String email, String password) {
        String mail = normalizeEmail(email);
        Optional<Row> found = jdbc.sql("SELECT id, full_name, email, phone_number, password_hash"
                + " FROM site_accounts WHERE lower(email) = :e")
            .param("e", mail)
            .query((rs, n) -> new Row(
                new Account(rs.getObject("id", UUID.class), rs.getString("full_name"),
                    rs.getString("email"), rs.getString("phone_number")),
                rs.getString("password_hash")))
            .optional();

        boolean fits = usable(password);
        boolean matches = encoder.matches(fits ? password : "x", found.map(Row::hash).orElse(dummyHash));
        if (found.isEmpty() || !fits || !matches) {
            throw new IllegalArgumentException(INVALID);
        }

        UUID id = found.get().account().id();
        jdbc.sql("UPDATE site_accounts SET last_login_at = now() WHERE id = :id").param("id", id).update();
        return new Session(newSession(id), found.get().account());
    }

    public Optional<Account> authenticate(String token) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT a.id, a.full_name, a.email, a.phone_number"
                + " FROM site_sessions s JOIN site_accounts a ON a.id = s.account_id"
                + " WHERE s.token_hash = :hash AND s.expires_at > now()")
            .param("hash", fingerprint(token))
            .query((rs, n) -> new Account(rs.getObject("id", UUID.class), rs.getString("full_name"),
                rs.getString("email"), rs.getString("phone_number")))
            .optional();
    }

    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        jdbc.sql("DELETE FROM site_sessions WHERE token_hash = :hash").param("hash", fingerprint(token)).update();
    }

    /** Deletes the account and its sign-ins. Enquiries it sent are kept, without the link to the account. */
    @Transactional
    public void deleteAccount(UUID accountId, String password) {
        String hash = jdbc.sql("SELECT password_hash FROM site_accounts WHERE id = :id")
            .param("id", accountId)
            .query(String.class)
            .optional()
            .orElseThrow(() -> new SiteAuthException("Please sign in again."));
        if (!usable(password) || !encoder.matches(password, hash)) {
            throw new IllegalArgumentException("That password is not right");
        }
        jdbc.sql("DELETE FROM site_accounts WHERE id = :id").param("id", accountId).update();
    }

    @Scheduled(cron = "0 20 3 * * *", zone = "Africa/Nairobi")
    public void purgeExpiredSessions() {
        jdbc.sql("DELETE FROM site_sessions WHERE expires_at < now()").update();
    }

    private String newSession(UUID accountId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);

        jdbc.sql("DELETE FROM site_sessions WHERE account_id = :a AND expires_at < now()").param("a", accountId).update();
        jdbc.sql("INSERT INTO site_sessions (token_hash, account_id, expires_at) VALUES (:hash, :a, :exp)")
            .param("hash", fingerprint(token))
            .param("a", accountId)
            .param("exp", Timestamp.from(Instant.now().plus(LIFETIME)))
            .update();
        // Keep only the newest few sign-ins of one account
        jdbc.sql("DELETE FROM site_sessions WHERE account_id = :a AND token_hash NOT IN"
                + " (SELECT token_hash FROM site_sessions WHERE account_id = :a ORDER BY created_at DESC LIMIT :keep)")
            .param("a", accountId)
            .param("keep", MAX_SESSIONS)
            .update();
        return token;
    }

    /** BCrypt reads at most 72 bytes, so longer passwords are refused instead of being quietly cut short. */
    private static boolean usable(String password) {
        return password != null && password.length() <= 64 && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private static String fingerprint(String token) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String clean(String text) {
        return text == null ? null : text.replaceAll("\\p{Cntrl}", " ").trim();
    }
}
