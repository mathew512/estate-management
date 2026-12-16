package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.SiteHttp;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SiteAccountApiTest extends ApiTestSupport {

    private static final String PASSWORD = "Correct-Horse-9";
    private static final String MESSAGE = "I would like to view the two bedroom.";

    @Test
    void registeringMakesAnAccountWithALowercasedEmailAndAHashedPassword() {
        String email = "Visitor." + shortId() + "@Example.com";

        Response created = register("Vera Visitor", email, PASSWORD);

        assertThat(created.status()).isEqualTo(201);
        String token = created.field("token");
        assertThat(token).isNotBlank();
        assertThat(created.body()).contains("\"email\":\"" + email.toLowerCase() + "\"");

        String hash = jdbc().sql("SELECT password_hash FROM site_accounts WHERE email = :e")
            .param("e", email.toLowerCase()).query(String.class).single();
        assertThat(hash).startsWith("$2").doesNotContain(PASSWORD);

        Response me = get("/api/v1/site/me", token, null);
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body()).contains("Vera Visitor");

        // only a fingerprint of the token is stored, never the token itself
        long raw = jdbc().sql("SELECT count(*) FROM site_sessions WHERE token_hash = :t")
            .param("t", token).query(Long.class).single();
        assertThat(raw).isZero();
    }

    @Test
    void theSameEmailCannotBeUsedTwiceWhateverItsCapitals() {
        String email = "twice." + shortId() + "@example.com";
        assertThat(register("First", email, PASSWORD).status()).isEqualTo(201);

        Response again = register("Second", email.toUpperCase(), PASSWORD);

        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("already exists");
    }

    @Test
    void badRegistrationsAreRefusedAndNothingIsStored() {
        String email = "bad." + shortId() + "@example.com";
        String[] bodies = {
            registerJson("Name", email, "0712345678", "short1", "true"),
            registerJson("Name", email, "0712345678", "x".repeat(65), "true"),
            registerJson("Name", "not-an-email", "0712345678", PASSWORD, "true"),
            registerJson("Name", email, "abc", PASSWORD, "true"),
            registerJson("", email, "0712345678", PASSWORD, "true"),
            registerJson("Name", email, "0712345678", PASSWORD, null),
            registerJson("Name", email, "0712345678", PASSWORD, "false"),
        };
        for (int i = 0; i < bodies.length; i++) {
            assertThat(post("/api/v1/site/register", null, bodies[i]).status()).as("body #" + i).isEqualTo(400);
        }
        long stored = jdbc().sql("SELECT count(*) FROM site_accounts WHERE email = :e").param("e", email)
            .query(Long.class).single();
        assertThat(stored).isZero();
    }

    @Test
    void signingInNeedsTheRightPasswordAndGivesTheSameAnswerForAnUnknownEmail() {
        String email = "login." + shortId() + "@example.com";
        register("Lena Login", email, PASSWORD);

        Response good = post("/api/v1/site/login", null, loginJson(email.toUpperCase(), PASSWORD));
        assertThat(good.status()).isEqualTo(200);
        assertThat(good.field("token")).isNotBlank();

        Response wrong = post("/api/v1/site/login", null, loginJson(email, "Wrong-Password-1"));
        Response unknown = post("/api/v1/site/login", null, loginJson("nobody." + shortId() + "@example.com", PASSWORD));
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(wrong.field("message")).isEqualTo("Invalid email or password");
        assertThat(unknown.field("message")).isEqualTo(wrong.field("message"));
    }

    @Test
    void signingOutEndsTheSignIn() {
        String token = register("Sam Signout", "out." + shortId() + "@example.com", PASSWORD).field("token");
        assertThat(get("/api/v1/site/me", token, null).status()).isEqualTo(200);

        assertThat(post("/api/v1/site/logout", token, null).status()).isEqualTo(204);

        assertThat(get("/api/v1/site/me", token, null).status()).isEqualTo(401);
        assertThat(post("/api/v1/site/logout", null, null).status()).isEqualTo(204);
    }

    @Test
    void anExpiredSignInIsRefused() {
        String email = "expiry." + shortId() + "@example.com";
        String token = register("Eve Expiry", email, PASSWORD).field("token");
        assertThat(get("/api/v1/site/me", token, null).status()).isEqualTo(200);

        jdbc().sql("UPDATE site_sessions SET expires_at = now() - interval '1 minute'"
                + " WHERE account_id = (SELECT id FROM site_accounts WHERE email = :e)")
            .param("e", email).update();

        Response expired = get("/api/v1/site/me", token, null);
        assertThat(expired.status()).isEqualTo(401);
        assertThat(expired.body()).contains("sign in again");
    }

    @Test
    void aWebsiteSignInIsUselessInTheStaffAppAndAStaffLoginIsUselessOnTheWebsite() {
        Staff admin = staff(Role.ADMIN);
        String token = register("Ivy Isolated", "iso." + shortId() + "@example.com", PASSWORD).field("token");

        // the visitor's token, sent every way it could be tried, opens nothing in the staff app
        assertThat(get("/api/v1/properties", token, null).status()).isEqualTo(403);
        assertThat(get("/api/v1/properties", null, token).status()).isEqualTo(403);
        assertThat(get("/api/v1/auth/me", null, token).status()).isEqualTo(403);
        assertThat(get("/api/v1/payments/ledger", null, token).status()).isEqualTo(403);

        // and a staff token is not a website sign-in, in either header
        assertThat(get("/api/v1/site/me", null, admin.token()).status()).isEqualTo(401);
        assertThat(get("/api/v1/site/me", admin.token(), null).status()).isEqualTo(401);
    }

    @Test
    void lookingForAHomeNeedsAnAccountWhileLandlordMessagesDoNot() {
        String rent = "Renter " + shortId();
        String landlord = "Landlord " + shortId();
        String bot = "Robot " + shortId();

        Response anonymousRent = api().send("POST", "/api/v1/public/enquiries", null, enquiryJson("RENT", rent, ""));
        assertThat(anonymousRent.status()).isEqualTo(401);
        assertThat(anonymousRent.body()).contains("create an account");
        assertThat(enquiries(rent)).isZero();

        assertThat(api().send("POST", "/api/v1/public/enquiries", null, enquiryJson("MANAGEMENT", landlord, "")).status())
            .isEqualTo(202);
        assertThat(enquiries(landlord)).isEqualTo(1);

        // a bot is still told it worked, and ignored
        assertThat(api().send("POST", "/api/v1/public/enquiries", null,
            enquiryJson("RENT", bot, "http://spam.example")).status()).isEqualTo(202);
        assertThat(enquiries(bot)).isZero();
    }

    @Test
    void aSignedInVisitorCanEnquireAndTheEnquiryRemembersWhichAccountSentIt() {
        String email = "renter." + shortId() + "@example.com";
        Response created = register("Rita Renter", email, PASSWORD);
        String token = created.field("token");
        String name = "Rita " + shortId();

        Response sent = post("/api/v1/site/enquiries", token, enquiryJson("RENT", name, ""));
        assertThat(sent.status()).isEqualTo(202);

        String linked = jdbc().sql("SELECT CAST(site_account_id AS text) FROM enquiries WHERE full_name = :n")
            .param("n", name).query(String.class).single();
        String accountId = jdbc().sql("SELECT CAST(id AS text) FROM site_accounts WHERE email = :e")
            .param("e", email).query(String.class).single();
        assertThat(linked).isEqualTo(accountId);

        String other = "Nobody " + shortId();
        assertThat(post("/api/v1/site/enquiries", null, enquiryJson("RENT", other, "")).status()).isEqualTo(401);
        assertThat(post("/api/v1/site/enquiries", "not-a-real-token-at-all-1234", enquiryJson("RENT", other, "")).status())
            .isEqualTo(401);
        assertThat(enquiries(other)).isZero();

        // the usual checks still apply
        assertThat(post("/api/v1/site/enquiries", token,
            enquiryJson("RENT", "Bad " + shortId(), "").replace("\"consent\":true", "\"consent\":false")).status())
            .isEqualTo(400);
    }

    @Test
    void anAccountCanBeDeletedWithItsPasswordAndEnquiriesAreKeptWithoutTheLink() {
        String email = "gone." + shortId() + "@example.com";
        String token = register("Gus Gone", email, PASSWORD).field("token");
        String name = "Gus " + shortId();
        post("/api/v1/site/enquiries", token, enquiryJson("RENT", name, ""));

        Response wrong = post("/api/v1/site/delete-account", token, "{\"password\":\"Wrong-Password-1\"}");
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.body()).contains("not right");
        assertThat(get("/api/v1/site/me", token, null).status()).isEqualTo(200);

        assertThat(post("/api/v1/site/delete-account", token, "{\"password\":\"" + PASSWORD + "\"}").status())
            .isEqualTo(204);

        assertThat(get("/api/v1/site/me", token, null).status()).isEqualTo(401);
        assertThat(post("/api/v1/site/login", null, loginJson(email, PASSWORD)).status()).isEqualTo(400);
        long accounts = jdbc().sql("SELECT count(*) FROM site_accounts WHERE email = :e").param("e", email)
            .query(Long.class).single();
        assertThat(accounts).isZero();
        assertThat(enquiries(name)).isEqualTo(1);
        long unlinked = jdbc().sql("SELECT count(*) FROM enquiries WHERE full_name = :n AND site_account_id IS NULL")
            .param("n", name).query(Long.class).single();
        assertThat(unlinked).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private Response register(String name, String email, String password) {
        return post("/api/v1/site/register", null, registerJson(name, email, "0712345678", password, "true"));
    }

    private Response post(String path, String siteToken, String json) {
        return SiteHttp.send(port, "POST", path, siteToken, null, json);
    }

    private Response get(String path, String siteToken, String bearer) {
        return SiteHttp.send(port, "GET", path, siteToken, bearer, null);
    }

    private long enquiries(String name) {
        return jdbc().sql("SELECT count(*) FROM enquiries WHERE full_name = :n").param("n", name)
            .query(Long.class).single();
    }

    private static String registerJson(String name, String email, String phone, String password, String consent) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"fullName\":\"").append(name).append("\",");
        sb.append("\"email\":\"").append(email).append("\",");
        sb.append("\"phoneNumber\":\"").append(phone).append("\",");
        sb.append("\"password\":\"").append(password).append("\"");
        if (consent != null) {
            sb.append(",\"consent\":").append(consent);
        }
        return sb.append("}").toString();
    }

    private static String loginJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String enquiryJson(String kind, String name, String website) {
        return "{\"kind\":\"" + kind + "\",\"fullName\":\"" + name + "\",\"phoneNumber\":\"0712345678\","
            + "\"message\":\"" + MESSAGE + "\",\"consent\":true,\"website\":\"" + website + "\"}";
    }
}
