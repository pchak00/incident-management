package com.incidentplatform.api;

import com.incidentplatform.support.PostgresTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class ManagementApiDisabledTest {
    @Autowired MockMvc mvc;

    @Test
    void requiresAuthenticationWithoutLocalProfile() throws Exception {
        mvc.perform(get("/api/services")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/services/1/activate").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/engineers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incidents")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incidents/1/events")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/incidents/1/report")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/incidents/1/resolve").with(csrf())).andExpect(status().isUnauthorized());
    }
}
