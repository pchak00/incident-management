package com.incidentplatform.api;

import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Entity.Incident;
import com.incidentplatform.Entity.Service;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.IncidentRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration;
import com.incidentplatform.support.TrustedIncidentCallerTestConfiguration.TestCaller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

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
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, TrustedIncidentCallerTestConfiguration.class})
@Transactional
class IncidentApiTest {
    @Autowired MockMvc mvc;
    @Autowired TestCaller caller;
    @Autowired ServiceRepository services;
    @Autowired EngineerRepository engineers;
    @Autowired IncidentRepository incidents;
    private String incidentPath;
    private long incidentId;
    private long serviceId;
    private long responderId;
    private long adminId;

    @BeforeEach
    void fixture() {
        var service = new Service("Checkout", "https://example.com/health");
        for (int i = 0; i < 3; i++) {
            service.recordFailedCheck();
        }
        serviceId = services.save(service).getId();
        incidentId = incidents.saveAndFlush(new Incident(service, "Checkout health check failed")).getId();
        incidentPath = "/api/incidents/" + incidentId;
        responderId = engineer("Robin", EngineerRole.RESPONDER);
        adminId = engineer("Alice", EngineerRole.ADMIN);
    }

    @Test
    void servesTheTrustedHumanLifecycleAndReportWorkflows() throws Exception {
        mvc.perform(get("/api/incidents").param("serviceId", String.valueOf(serviceId))
                        .param("status", "OPEN").param("unresolvedOnly", "true").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(incidentId))
                .andExpect(jsonPath("$.items[0].service.healthStatus").value("UNHEALTHY"))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(incidentPath)).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Checkout health check failed"))
                .andExpect(jsonPath("$.reportAvailable").value(false));
        mvc.perform(get(incidentPath + "/report")).andExpect(status().isNotFound());

        try (var ignored = caller.as(responderId)) {
            mvc.perform(post(incidentPath + "/acknowledge").header("X-Engineer-Id", adminId)
                            .contentType(APPLICATION_JSON).content("{\"actorId\":" + adminId + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                    .andExpect(jsonPath("$.acknowledgedBy.id").value(responderId));
        }
        try (var ignored = caller.as(adminId)) {
            mvc.perform(post(incidentPath + "/assign").contentType(APPLICATION_JSON)
                            .content("{\"assigneeId\":" + responderId + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WORKING"))
                    .andExpect(jsonPath("$.leadEngineer.id").value(responderId));
        }
        try (var ignored = caller.as(responderId)) {
            mvc.perform(post(incidentPath + "/resolve"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVED"))
                    .andExpect(jsonPath("$.service.healthStatus").value("UNHEALTHY"))
                    .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
            mvc.perform(post(incidentPath + "/report").contentType(APPLICATION_JSON)
                            .content("{\"content\":\"" + "🚀".repeat(20_000) + "\"}"))
                    .andExpect(status().isCreated()).andExpect(header().string("Location", incidentPath + "/report"))
                    .andExpect(jsonPath("$.author.id").value(responderId));
            mvc.perform(put(incidentPath + "/report").contentType(APPLICATION_JSON)
                            .content("{\"content\":\"<b>Plain text</b>\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("<b>Plain text</b>"));
        }

        mvc.perform(get(incidentPath + "/report")).andExpect(status().isOk())
                .andExpect(jsonPath("$.author.name").value("Robin"))
                .andExpect(jsonPath("$.content").value("<b>Plain text</b>"));
        mvc.perform(get(incidentPath)).andExpect(jsonPath("$.reportAvailable").value(true));
        mvc.perform(get(incidentPath + "/events").param("size", "3"))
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
        mvc.perform(get(incidentPath + "/events").param("size", "3").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].type").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].actor.id").value(responderId));
    }

    @Test
    void rejectsForgedIdentityAndRetainsLocalOriginRestrictions() throws Exception {
        mvc.perform(post(incidentPath + "/acknowledge").header("X-Engineer-Id", adminId)
                        .header("X-Roles", "ADMIN").contentType(APPLICATION_JSON)
                        .content("{\"acknowledgedBy\":" + adminId + "}"))
                .andExpect(status().isUnauthorized()).andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:unauthenticated"));

        try (var ignored = caller.as(responderId)) {
            mvc.perform(post(incidentPath + "/assign").header("X-Engineer-Id", adminId)
                            .header("X-Roles", "ADMIN").contentType(APPLICATION_JSON)
                            .content("{\"assigneeId\":" + responderId + "}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.type").value("urn:incident-management:problem:forbidden"));
            mvc.perform(post(incidentPath + "/assign").contentType(APPLICATION_JSON)
                            .content("{\"assigneeId\":" + responderId + ",\"performedBy\":" + adminId + "}"))
                    .andExpect(status().isBadRequest());
            mvc.perform(post(incidentPath + "/acknowledge").header("Origin", "https://elsewhere.example.com"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(incidentPath).with(request -> {
            request.setServerName("elsewhere.example.com");
            return request;
        })).andExpect(status().isForbidden());
        mvc.perform(get(incidentPath)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
    }

    @Test
    void validatesRequestsAndReportsConflictsAndMissingResources() throws Exception {
        mvc.perform(get("/api/incidents").param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/incidents").param("status", "bad")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/incidents/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/incidents/999999/events")).andExpect(status().isNotFound());

        try (var ignored = caller.as(adminId)) {
            mvc.perform(post(incidentPath + "/assign").contentType(APPLICATION_JSON).content("{\"assigneeId\":0}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0]").exists());
            mvc.perform(post(incidentPath + "/report").contentType(APPLICATION_JSON).content("{\"content\":\" \"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0]").exists());
            mvc.perform(post(incidentPath + "/report").contentType(APPLICATION_JSON)
                            .content("{\"content\":\"" + "x".repeat(20_001) + "\"}"))
                    .andExpect(status().isBadRequest());
            mvc.perform(post(incidentPath + "/resolve")).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value("urn:incident-management:problem:conflict"));
            mvc.perform(post("/api/incidents/999999/acknowledge")).andExpect(status().isNotFound());
        }
    }

    private long engineer(String name, EngineerRole role) {
        var engineer = new Engineer(name, "SRE", name + "@incident-api.example.com");
        engineer.addRole(role);
        return engineers.save(engineer).getId();
    }
}
