package com.incidentplatform.api;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import({PostgresTestConfiguration.class, TestAccounts.class})
@Transactional
class SecurityApiTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired MockMvc mvc;
    @Autowired TestAccounts.Fixtures fixtures;
    @Autowired EngineerRepository engineers;
    @Autowired AuthenticationAccountRepository accounts;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void csrfAndSessionFixationProtectBothLoginAndLogout() throws Exception {
        var account = fixtures.create("Responder", EngineerRole.RESPONDER);
        mvc.perform(get("/api/services")).andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
        mvc.perform(loginRequest(account.email(), account.password())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:csrf"));

        var seed = token(null);
        String before = seed.session().getId();
        var authenticated = login(account, seed);
        var session = authenticated.session();
        assertThat(session.getId()).isNotEqualTo(before);
        var context = (SecurityContext) session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(context.getAuthentication().getCredentials()).isNull();
        assertThat(((UserDetails) context.getAuthentication().getPrincipal()).getPassword()).isNull();
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(account.id())).andExpect(jsonPath("$.roles[0]").value("RESPONDER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));

        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(seed.apply(post("/api/auth/logout").session(session))).andExpect(status().isForbidden());
        mvc.perform(authenticated.apply(post("/api/auth/logout"))).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();

        var anonymous = token(null);
        mvc.perform(anonymous.apply(post("/api/auth/logout"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownAndIncorrectCredentialsAreIndistinguishableAndBcryptIsUsed() throws Exception {
        var account = fixtures.create("Alice", EngineerRole.ADMIN);
        String stored = accounts.findById(account.id()).orElseThrow().passwordHash();
        assertThat(stored.startsWith("$2")).isTrue();
        assertThat(stored.equals(account.password())).isFalse();
        assertThat(passwordEncoder.matches(account.password(), stored)).isTrue();

        var token = token(null);
        String wrong = UUID.randomUUID().toString();
        var unknown = mvc.perform(token.apply(loginRequest("missing@auth-fixture.example.org", wrong)))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        var existing = mvc.perform(token.apply(loginRequest(account.email(), wrong)))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(JSON.readTree(unknown)).isEqualTo(JSON.readTree(existing));

        mvc.perform(token.apply(loginRequest(account.email(), "é".repeat(37))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.type").value("urn:incident-management:problem:invalid-credentials"));
    }

    @Test
    void rolelessUsersCanAuthenticateAndRoleChangesApplyToExistingSessions() throws Exception {
        var admin = fixtures.create("Admin", EngineerRole.ADMIN);
        var responder = fixtures.create("Responder", EngineerRole.RESPONDER);
        var roleless = fixtures.create("Observer");
        var adminSession = login(admin, token(null));
        var responderSession = login(responder, token(null));
        var observerSession = login(roleless, token(null));

        mvc.perform(get("/api/auth/me").session(observerSession.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").isEmpty());
        mvc.perform(get("/api/incidents").session(observerSession.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/services").session(responderSession.session())).andExpect(status().isOk());
        mvc.perform(get("/api/engineers").session(responderSession.session())).andExpect(status().isOk());
        mvc.perform(responderSession.apply(post("/api/services"))).andExpect(status().isForbidden());
        mvc.perform(responderSession.apply(post("/api/engineers/" + roleless.id() + "/account")))
                .andExpect(status().isForbidden());

        mvc.perform(adminSession.apply(put("/api/engineers/" + responder.id() + "/roles"))
                        .contentType(APPLICATION_JSON).content("{\"roles\":[]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(responderSession.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").isEmpty());
        mvc.perform(get("/api/services").session(responderSession.session())).andExpect(status().isForbidden());
        mvc.perform(responderSession.apply(post("/api/incidents/1/acknowledge"))).andExpect(status().isForbidden());
    }

    @Test
    void provisionsChangesAndResetsPasswordsAndRejectsExistingSessions() throws Exception {
        var admin = fixtures.create("Admin", EngineerRole.ADMIN);
        var adminSession = login(admin, token(null));
        var engineer = new Engineer("Candidate", "Engineer", "candidate@auth-fixture.example.org");
        engineer.addRole(EngineerRole.RESPONDER);
        engineer = engineers.saveAndFlush(engineer);
        String path = "/api/engineers/" + engineer.getId() + "/account";
        String initial = UUID.randomUUID().toString();

        mvc.perform(adminSession.apply(post(path)).contentType(APPLICATION_JSON).content(passwordBody("short")))
                .andExpect(status().isBadRequest());
        mvc.perform(adminSession.apply(post(path)).contentType(APPLICATION_JSON).content(passwordBody("🚀".repeat(19))))
                .andExpect(status().isBadRequest());
        mvc.perform(adminSession.apply(post(path)).contentType(APPLICATION_JSON).content(passwordBody(initial)))
                .andExpect(status().isCreated());
        mvc.perform(adminSession.apply(post(path)).contentType(APPLICATION_JSON).content(passwordBody(initial)))
                .andExpect(status().isConflict());

        var initialLogin = new TestAccounts.Login(engineer.getId(), engineer.getEmail(), initial);
        var first = login(initialLogin, token(null));
        var second = login(initialLogin, token(null));
        String changed = "é".repeat(36);
        mvc.perform(first.apply(post("/api/auth/change-password")).contentType(APPLICATION_JSON)
                        .content(changeBody(UUID.randomUUID().toString(), changed)))
                .andExpect(status().isUnauthorized());
        mvc.perform(first.apply(post("/api/auth/change-password")).contentType(APPLICATION_JSON)
                        .content(changeBody(initial, changed)))
                .andExpect(status().isNoContent());
        assertThat(first.session().isInvalid()).isTrue();
        mvc.perform(get("/").session(second.session())).andExpect(status().isOk());
        mvc.perform(get("/index.html").session(second.session())).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(second.session())).andExpect(status().isUnauthorized());
        assertThat(second.session().isInvalid()).isTrue();
        mvc.perform(token(null).apply(loginRequest(initialLogin.email(), initial))).andExpect(status().isUnauthorized());

        var changedLogin = new TestAccounts.Login(engineer.getId(), engineer.getEmail(), changed);
        var third = login(changedLogin, token(null));
        var fourth = login(changedLogin, token(null));
        String reset = UUID.randomUUID().toString();
        mvc.perform(adminSession.apply(post(path + "/reset-password"))
                        .contentType(APPLICATION_JSON).content(passwordBody(reset)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(third.session())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").session(fourth.session())).andExpect(status().isUnauthorized());
        mvc.perform(token(null).apply(loginRequest(changedLogin.email(), changed))).andExpect(status().isUnauthorized());
        var resetSession = login(new TestAccounts.Login(engineer.getId(), engineer.getEmail(), reset), token(null));
        mvc.perform(get("/api/auth/me").session(resetSession.session())).andExpect(status().isOk());
        assertThat(accounts.findById(engineer.getId()).orElseThrow().credentialRevision()).isEqualTo(2);
    }

    private SessionToken login(TestAccounts.Login account, SessionToken initial) throws Exception {
        var result = mvc.perform(initial.apply(loginRequest(account.email().toUpperCase(java.util.Locale.ROOT),
                        account.password())))
                .andExpect(status().isNoContent()).andReturn();
        return token((MockHttpSession) result.getRequest().getSession(false));
    }

    private SessionToken token(MockHttpSession session) throws Exception {
        var request = get("/api/auth/csrf");
        if (session != null) {
            request.session(session);
        }
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        var body = JSON.readTree(result.getResponse().getContentAsString());
        return new SessionToken((MockHttpSession) result.getRequest().getSession(false),
                body.get("headerName").asString(), body.get("token").asString());
    }

    private static MockHttpServletRequestBuilder loginRequest(String email, String password) {
        return post("/api/auth/login").contentType(APPLICATION_FORM_URLENCODED)
                .param("email", email).param("password", password);
    }

    private static String passwordBody(String password) {
        return JSON.writeValueAsString(java.util.Map.of("password", password));
    }

    private static String changeBody(String current, String replacement) {
        return JSON.writeValueAsString(java.util.Map.of("currentPassword", current, "newPassword", replacement));
    }

    private record SessionToken(MockHttpSession session, String header, String token) {
        MockHttpServletRequestBuilder apply(MockHttpServletRequestBuilder request) {
            return request.session(session).header(header, token).with(servlet -> {
                // Model the session cookie the client sends after obtaining the CSRF token.
                servlet.setRequestedSessionId(session.getId());
                servlet.setRequestedSessionIdFromCookie(true);
                servlet.setRequestedSessionIdValid(true);
                return servlet;
            });
        }

        @Override
        public String toString() {
            return "Test session";
        }
    }
}
