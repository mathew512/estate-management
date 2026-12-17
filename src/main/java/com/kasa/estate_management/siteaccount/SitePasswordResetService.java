package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.common.PhoneNumbers;
import com.kasa.estate_management.notification.model.NotificationType;
import com.kasa.estate_management.notification.service.NotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** A forgotten website password: a 6-digit code goes by SMS to the phone saved on the account. */
@Service
public class SitePasswordResetService {

    private record Target(UUID id, String phone) {}

    private record Code(UUID id, String hash, Instant expiresAt, int attempts) {}

    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_REQUESTS_PER_HOUR = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final PasswordEncoder encoder;
    private final NotificationService notificationService;
    private final SiteAccountService accounts;
    private final AuditService audit;
    private final String company;

    public SitePasswordResetService(DataSource dataSource, PasswordEncoder encoder,
                                    NotificationService notificationService, SiteAccountService accounts,
                                    AuditService audit,
                                    @Value("${app.company-name:Kasa Estate}") String company) {
        this.jdbc = JdbcClient.create(dataSource);
        this.encoder = encoder;
        this.notificationService = notificationService;
        this.accounts = accounts;
        this.audit = audit;
        this.company = company;
    }

    /**
     * Sends a code if the email belongs to an account. Does nothing otherwise, and the caller cannot tell
     * which case happened. At most three codes an hour are issued per account.
     */
    @Transactional
    public void request(String email) {
        Optional<Target> found = find(email);
        if (found.isEmpty()) {
            return;
        }
        Target target = found.get();
        String msisdn = PhoneNumbers.normalizeKenyan(target.phone());
        if (msisdn == null) {
            return;
        }

        Long recent = jdbc.sql("SELECT count(*) FROM site_password_resets"
                + " WHERE account_id = :a AND created_at > now() - interval '1 hour'")
            .param("a", target.id())
            .query(Long.class)
            .single();
        if (recent != null && recent >= MAX_REQUESTS_PER_HOUR) {
            return;
        }

        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        jdbc.sql("INSERT INTO site_password_resets (account_id, code_hash, expires_at) VALUES (:a, :hash, :exp)")
            .param("a", target.id())
            .param("hash", encoder.encode(code))
            .param("exp", Timestamp.from(Instant.now().plus(CODE_TTL)))
            .update();

        String message = "Your " + company + " website password reset code is " + code
            + ". It expires in 10 minutes. Never share this code. - " + company;
        notificationService.queueSms("+" + msisdn, message, NotificationType.PASSWORD_RESET, null);
    }

    /**
     * Returns true if the password was changed. Returns false, rather than throwing, for every failure: a
     * thrown exception would roll back the attempt counter this method just increased.
     */
    @Transactional
    public boolean confirm(String email, String code, String newPassword) {
        String digits = code == null ? "" : code.trim();
        Optional<Target> found = find(email);
        if (found.isEmpty() || !digits.matches("[0-9]{6}")) {
            return false;
        }
        Target target = found.get();

        Optional<Code> latest = jdbc.sql("SELECT id, code_hash, expires_at, attempts FROM site_password_resets"
                + " WHERE account_id = :a AND used_at IS NULL ORDER BY created_at DESC LIMIT 1 FOR UPDATE")
            .param("a", target.id())
            .query((rs, n) -> new Code(rs.getObject("id", UUID.class), rs.getString("code_hash"),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(), rs.getInt("attempts")))
            .optional();
        if (latest.isEmpty()) {
            return false;
        }
        Code open = latest.get();
        if (open.expiresAt().isBefore(Instant.now()) || open.attempts() >= MAX_ATTEMPTS) {
            return false;
        }

        jdbc.sql("UPDATE site_password_resets SET attempts = attempts + 1 WHERE id = :id").param("id", open.id()).update();
        if (!encoder.matches(digits, open.hash())) {
            return false;
        }

        accounts.setPassword(target.id(), newPassword); // also signs the account out everywhere
        jdbc.sql("UPDATE site_password_resets SET used_at = now() WHERE account_id = :a AND used_at IS NULL")
            .param("a", target.id())
            .update();

        // The code and the phone number are never written to the audit log.
        audit.recordAs(null, null, AuditAction.SITE_ACCOUNT_PASSWORD_RESET_BY_CODE, "SITE_ACCOUNT", target.id(),
            "Password changed using an SMS code");
        return true;
    }

    @Scheduled(cron = "0 25 3 * * *", zone = "Africa/Nairobi")
    public void purgeOldCodes() {
        jdbc.sql("DELETE FROM site_password_resets WHERE created_at < now() - interval '1 day'").update();
    }

    private Optional<Target> find(String email) {
        String mail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return jdbc.sql("SELECT id, phone_number FROM site_accounts WHERE lower(email) = :e")
            .param("e", mail)
            .query((rs, n) -> new Target(rs.getObject("id", UUID.class), rs.getString("phone_number")))
            .optional();
    }
}
