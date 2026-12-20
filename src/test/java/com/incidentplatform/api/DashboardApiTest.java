package com.incidentplatform.api;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.support.MockSessionLogin;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import({PostgresTestConfiguration.class, TestAccounts.class})
@Transactional
class DashboardApiTest {
    @Autowired MockMvc mvc;
    @Autowired TestAccounts.Fixtures accounts;
    @Autowired EngineerRepository engineers;

    @Test
    void dashboardShellAndLocalAssetsArePublicUnderTheContentPolicy() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", not(containsString("unsafe-inline"))))
                .andExpect(content().string(containsString("/void/js/app.js")));
        mvc.perform(get("/void/js/app.js")).andExpect(status().isOk());
        mvc.perform(get("/void/assets/favicon.svg")).andExpect(status().isOk());
        mvc.perform(get("/void/fonts/IBMPlexMono-Regular.woff2")).andExpect(status().isOk());
    }

    @Test
    void onlyAdministratorsSeeProvisioningStatusInEngineerLists() throws Exception {
        var administrator = accounts.create("Administrator", EngineerRole.ADMIN);
        var responder = accounts.create("Responder", EngineerRole.RESPONDER);
        var candidate = engineers.saveAndFlush(new Engineer("Candidate", "Engineer", "unprovisioned@example.org"));
        var adminSession = MockSessionLogin.login(mvc, administrator);
        var json = JsonMapper.builder().build();
        var adminResponse = mvc.perform(get("/api/engineers").param("includeAccountStatus", "true").session(adminSession)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var rows = json.readTree(adminResponse).path("items").values();
        assertThat(rows).anySatisfy(row -> {
            assertThat(row.path("id").asLong()).isEqualTo(administrator.id());
            assertThat(row.path("accountProvisioned").asBoolean()).isTrue();
        }).anySatisfy(row -> {
            assertThat(row.path("id").asLong()).isEqualTo(candidate.getId());
            assertThat(row.path("accountProvisioned").isBoolean()).isTrue();
            assertThat(row.path("accountProvisioned").asBoolean()).isFalse();
        }).allSatisfy(row -> {
            assertThat(row.has("passwordHash")).isFalse();
            assertThat(row.has("credentialRevision")).isFalse();
        });
        var responderSession = MockSessionLogin.login(mvc, responder);
        var responderResponse = mvc.perform(get("/api/engineers").param("includeAccountStatus", "true").session(responderSession)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(responderResponse).path("items").values()).isNotEmpty()
                .allSatisfy(row -> assertThat(row.has("accountProvisioned")).isFalse());
    }

    @Test
    void schedulerFlagIsOperationalDataAndDoesNotExposeEndpointConfiguration() throws Exception {
        mvc.perform(get("/api/monitoring/status")).andExpect(status().isUnauthorized());
        var roleless = MockSessionLogin.login(mvc, accounts.create("Roleless"));
        mvc.perform(get("/api/monitoring/status").session(roleless)).andExpect(status().isForbidden());
        var responder = MockSessionLogin.login(mvc, accounts.create("Responder", EngineerRole.RESPONDER));
        mvc.perform(get("/api/monitoring/status").session(responder)).andExpect(status().isOk())
                .andExpect(content().json("""
                        {"enabled":false}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        mvc.perform(post("/api/services").session(responder)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:csrf"));
    }
}
