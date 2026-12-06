package com.mailpilot.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.test.MailPilotIntegrationTest;
import com.mailpilot.common.test.TestJwt;
import com.mailpilot.common.web.UuidBytes;
import com.mailpilot.common.web.UuidV7;
import com.mailpilot.identity.access.application.PermissionCatalog;
import com.mailpilot.identity.access.application.SystemRoles;
import com.mailpilot.identity.account.application.AccountProvisioning;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.session.application.SessionRegistry;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Module 3.3: where a person is signed in, and signing out elsewhere. */
@MailPilotIntegrationTest
class SessionsIntegrationTest {

    private static final String PASSWORD = "Correct#Horse9";
    private static final String WEB = "mailpilot-web";
    private static final String CALLBACK = "http://localhost:5174/auth/callback";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    AccountProvisioning provisioning;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    SessionRegistry registry;

    private record Person(UUID tenant, UserAccount account, String email) {}

    private Person person() {
        UUID tenant = UuidV7.next();
        String email = "s-" + UUID.randomUUID() + "@test.local";
        UserAccount account = provisioning
                .createTenantUser(tenant, email, "Sam Sessions", PASSWORD, SystemRoles.VIEWER, null)
                .orElseThrow();
        return new Person(tenant, account, email);
    }

    private record Browser(UUID sid, MockHttpSession session) {}

    private Browser signIn(Person p) throws Exception {
        SignInFlow.Result r = new SignInFlow(mvc, json).signIn(WEB, CALLBACK, p.email(), PASSWORD, () -> "000000");
        assertThat(r.status()).isEqualTo(200);
        // The test context verifies TestJwt tokens only; read the claim from identity's own token.
        String payload = r.body().get("access_token").asText().split("[.]")[1];
        String sid = json.readTree(java.util.Base64.getUrlDecoder().decode(payload))
                .path("sid")
                .asText(null);
        assertThat(sid).as("access token names its session").isNotBlank();
        return new Browser(UUID.fromString(sid), r.session());
    }

    private String api(Person p, Browser b) {
        return TestJwt.tenantUser(p.tenant(), p.account().getId())
                .claim("sid", b.sid().toString())
                .bearer();
    }

    /** What the app's silent renewal does: ask for a new code with the identity-service session. */
    private String renew(Browser b) throws Exception {
        URI authorize = URI.create("http://localhost/oauth2/authorize?response_type=code&client_id=" + WEB
                + "&redirect_uri=" + java.net.URLEncoder.encode(CALLBACK, "UTF-8")
                + "&scope=openid%20profile&state=st-2"
                + "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256");
        return mvc.perform(get(authorize).session(b.session()).accept(MediaType.TEXT_HTML))
                .andReturn()
                .getResponse()
                .getRedirectedUrl();
    }

    private String endReason(UUID sid) {
        return jdbc.sql("SELECT end_reason FROM user_session WHERE id = ?")
                .param(UuidBytes.toBytes(sid))
                .query(String.class)
                .optional()
                .orElse(null);
    }

    @Test
    void peopleSeeTheirSessionsAndSignOutTheOthers() throws Exception {
        Person p = person();
        Browser laptop = signIn(p);
        Browser phone = signIn(p);
        assertThat(laptop.sid()).isNotEqualTo(phone.sid());

        mvc.perform(get("/api/v1/identity/me/sessions").header("Authorization", api(p, laptop)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[?(@.id == '" + laptop.sid() + "')].current")
                        .value(true))
                .andExpect(jsonPath("$.data[?(@.id == '" + phone.sid() + "')].current")
                        .value(false));

        mvc.perform(post("/api/v1/identity/me/sessions:end-others").header("Authorization", api(p, laptop)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ended").value(1));
        assertThat(endReason(phone.sid())).isEqualTo("REVOKED");

        // The phone is sent back to the sign-in page; the laptop carries on.
        assertThat(renew(phone)).endsWith("/login");
        assertThat(renew(laptop)).startsWith(CALLBACK).contains("code=");
        mvc.perform(get("/api/v1/identity/me/sessions").header("Authorization", api(p, laptop)))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].current").value(true));
    }

    @Test
    void nobodyEndsSomeoneElsesSession() throws Exception {
        Person owner = person();
        Browser mine = signIn(owner);
        Person other = person();
        Browser theirs = signIn(other);

        mvc.perform(post("/api/v1/identity/me/sessions/" + mine.sid() + ":end")
                        .header("Authorization", api(other, theirs)))
                .andExpect(status().isNotFound());
        assertThat(endReason(mine.sid())).isNull();
        mvc.perform(get("/api/v1/identity/me/sessions").header("Authorization", api(other, theirs)))
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(theirs.sid().toString()));

        mvc.perform(post("/api/v1/identity/me/sessions/" + mine.sid() + ":end")
                        .header("Authorization", api(owner, mine)))
                .andExpect(status().isOk());
        assertThat(endReason(mine.sid())).isEqualTo("REVOKED");
        mvc.perform(get("/api/v1/identity/me/sessions")).andExpect(status().isUnauthorized());
    }

    @Test
    void deactivationEndsEverySession() throws Exception {
        Person p = person();
        Browser b = signIn(p);
        String admin = TestJwt.tenantUser(p.tenant())
                .roles(SystemRoles.TENANT_OWNER)
                .perms(PermissionCatalog.TENANT.toArray(String[]::new))
                .bearer();
        mvc.perform(post("/api/v1/identity/users/" + p.account().getId() + ":deactivate")
                        .header("Authorization", admin))
                .andExpect(status().isOk());
        assertThat(endReason(b.sid())).isEqualTo("DEACTIVATED");
        assertThat(renew(b)).endsWith("/login");
    }

    private java.util.List<String> newDeviceEvents(Person p) {
        return jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = 'NewDeviceSignIn'")
                .param(UuidBytes.toBytes(p.tenant()))
                .query(String.class)
                .list();
    }

    @Test
    void aSignInFromAnUnfamiliarBrowserAndAddressIsFlagged() throws Exception {
        Person p = person();
        UUID user = p.account().getId();
        String chrome = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36";
        String firefox = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";

        registry.register(user, "first", "10.0.0.1", chrome); // the first sign-in ever is not flagged
        registry.register(user, "same-browser", "10.0.0.2", chrome); // known browser, new network
        registry.register(user, "same-network", "10.0.0.1", firefox); // known network, new browser
        assertThat(newDeviceEvents(p)).isEmpty();

        String safari = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Version/18.0 Mobile Safari/604.1";
        UUID stranger = registry.register(user, "stranger", "198.51.100.9", safari);
        registry.register(user, "stranger", "198.51.100.9", safari); // the same sign-in again: no second notice
        java.util.List<String> events = newDeviceEvents(p);
        assertThat(events).hasSize(1);
        var notice = json.readTree(events.get(0));
        assertThat(notice.get("email").asText()).isEqualTo(p.email());
        assertThat(notice.get("device").asText()).isEqualTo("Safari on iOS");
        assertThat(notice.get("ip").asText()).isEqualTo("198.51.100.9");
        assertThat(notice.get("sessionsUrl").asText()).endsWith("/account");

        String audit = jdbc.sql(
                        "SELECT CAST(payload AS CHAR) FROM outbox_event WHERE tenant_id = ? AND event_type = 'AuditableActionPerformed'"
                                + " AND CAST(payload AS CHAR) LIKE '%identity.session.new_device%'")
                .param(UuidBytes.toBytes(p.tenant()))
                .query(String.class)
                .single();
        assertThat(json.readTree(audit).get("entityId").asText()).isEqualTo(stranger.toString());
    }
}
