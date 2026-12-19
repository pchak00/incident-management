package com.incidentplatform.api;

import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TestAccounts;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static com.incidentplatform.support.MockSessionLogin.as;
import static com.incidentplatform.support.MockSessionLogin.login;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("local-management")
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Import({PostgresTestConfiguration.class, TestAccounts.class})
@Transactional
class IncidentApiTest {
    @Autowired MockMvc mvc;
    @Autowired TestAccounts.Fixtures accounts;
    @Autowired ServiceRepository services;
    @Autowired IncidentRepository incidents;
    private String incidentPath;
    private long incidentId;
    private long serviceId;
    private long responderId;
    private long adminId;
    private MockHttpSession adminSession;
    private MockHttpSession responderSession;

    @BeforeEach
    void fixture() throws Exception {
        var service = new Service("Checkout", "https://example.com/health");
        for (int i = 0; i < 3; i++) {
            service.recordFailedCheck();
        }
        serviceId = services.save(service).getId();
        incidentId = incidents.saveAndFlush(new Incident(service, "Checkout health check failed")).getId();
        incidentPath = "/api/incidents/" + incidentId;
        var responder = accounts.create("Robin", EngineerRole.RESPONDER);
        var admin = accounts.create("Alice", EngineerRole.ADMIN);
        responderId = responder.id();
        adminId = admin.id();
        responderSession = login(mvc, responder);
        adminSession = login(mvc, admin);
    }

    @Test
    void servesTheTrustedHumanLifecycleAndReportWorkflows() throws Exception {
        perform(responderSession, get("/api/incidents").param("serviceId", String.valueOf(serviceId))
                        .param("status", "OPEN").param("unresolvedOnly", "true").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(incidentId))
                .andExpect(jsonPath("$.items[0].service.healthStatus").value("UNHEALTHY"))
                .andExpect(jsonPath("$.totalElements").value(1));
        perform(responderSession, get(incidentPath)).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Checkout health check failed"))
                .andExpect(jsonPath("$.reportAvailable").value(false));
        perform(responderSession, get(incidentPath + "/report")).andExpect(status().isNotFound());

        perform(responderSession, post(incidentPath + "/acknowledge").header("X-Engineer-Id", adminId)
                        .contentType(APPLICATION_JSON).content("{\"actorId\":" + adminId + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedBy.id").value(responderId));
        perform(adminSession, post(incidentPath + "/assign").contentType(APPLICATION_JSON)
                        .content("{\"assigneeId\":" + responderId + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WORKING"))
                .andExpect(jsonPath("$.leadEngineer.id").value(responderId));
        perform(responderSession, post(incidentPath + "/resolve"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.service.healthStatus").value("UNHEALTHY"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
        perform(responderSession, post(incidentPath + "/report").contentType(APPLICATION_JSON)
                        .content("{\"content\":\"" + "🚀".repeat(20_000) + "\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("Location", incidentPath + "/report"))
                .andExpect(jsonPath("$.author.id").value(responderId));
        perform(responderSession, put(incidentPath + "/report").contentType(APPLICATION_JSON)
                        .content("{\"content\":\"<b>Plain text</b>\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("<b>Plain text</b>"));

        perform(responderSession, get(incidentPath + "/report")).andExpect(status().isOk())
                .andExpect(jsonPath("$.author.name").value("Robin"))
                .andExpect(jsonPath("$.content").value("<b>Plain text</b>"));
        perform(responderSession, get(incidentPath)).andExpect(jsonPath("$.reportAvailable").value(true));
        perform(responderSession, get(incidentPath + "/events").param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.items[0].type").value("CREATED"))
                .andExpect(jsonPath("$.items[0].origin").value("SYSTEM"))
                .andExpect(jsonPath("$.items[0].actor").doesNotExist())
                .andExpect(jsonPath("$.items[1].type").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.items[1].actor.id").value(responderId))
                .andExpect(jsonPath("$.items[2].type").value("LEAD_ASSIGNED"))
                .andExpect(jsonPath("$.items[2].origin").value("HUMAN"))
                .andExpect(jsonPath("$.items[2].actor.id").value(adminId));
        perform(responderSession, get(incidentPath + "/events").param("size", "3").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].type").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].actor.id").value(responderId));
    }

    @Test
    void rejectsForgedIdentityAndRetainsLocalOriginRestrictions() throws Exception {
        mvc.perform(post(incidentPath + "/acknowledge").with(csrf()).header("X-Engineer-Id", adminId)
                        .header("X-Roles", "ADMIN").contentType(APPLICATION_JSON)
                        .content("{\"acknowledgedBy\":" + adminId + "}"))
                .andExpect(status().isUnauthorized()).andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:unauthenticated"));

        perform(responderSession, post(incidentPath + "/assign").header("X-Engineer-Id", adminId)
                        .header("X-Roles", "ADMIN").contentType(APPLICATION_JSON)
                        .content("{\"assigneeId\":" + responderId + "}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.type").value("urn:incident-management:problem:forbidden"));
        perform(adminSession, post(incidentPath + "/assign").contentType(APPLICATION_JSON)
                        .content("{\"assigneeId\":" + responderId + ",\"performedBy\":" + adminId + "}"))
                .andExpect(status().isBadRequest());
        perform(responderSession, post(incidentPath + "/acknowledge").header("Origin", "https://elsewhere.example.com"))
                .andExpect(status().isForbidden());
        perform(responderSession, get(incidentPath).with(request -> {
            request.setServerName("elsewhere.example.com");
            return request;
        })).andExpect(status().isForbidden());
        perform(responderSession, get(incidentPath)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void validatesRequestsAndReportsConflictsAndMissingResources() throws Exception {
        perform(responderSession, get("/api/incidents").param("size", "101")).andExpect(status().isBadRequest());
        perform(responderSession, get("/api/incidents").param("status", "bad")).andExpect(status().isBadRequest());
        perform(responderSession, get("/api/incidents/999999")).andExpect(status().isNotFound());
        perform(responderSession, get("/api/incidents/999999/events")).andExpect(status().isNotFound());

        perform(adminSession, post(incidentPath + "/assign").contentType(APPLICATION_JSON).content("{\"assigneeId\":0}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0]").exists());
        perform(adminSession, post(incidentPath + "/report").contentType(APPLICATION_JSON).content("{\"content\":\" \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0]").exists());
        perform(adminSession, post(incidentPath + "/report").contentType(APPLICATION_JSON)
                        .content("{\"content\":\"" + "x".repeat(20_001) + "\"}"))
                .andExpect(status().isBadRequest());
        perform(adminSession, post(incidentPath + "/resolve")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:conflict"));
        perform(adminSession, post("/api/incidents/999999/acknowledge")).andExpect(status().isNotFound());
    }

    private ResultActions perform(MockHttpSession session, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(as(session, request));
    }
}
