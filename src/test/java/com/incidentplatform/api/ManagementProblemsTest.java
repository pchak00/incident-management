package com.incidentplatform.api;

import com.incidentplatform.application.ServiceManagement;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ManagementProblemsTest {
    @Test
    void unexpectedIllegalStateRemainsA500AndHidesInternalDetails() throws Exception {
        var services = mock(ServiceManagement.class);
        when(services.get(1)).thenThrow(new IllegalStateException("internal database diagnostic"));
        var mvc = MockMvcBuilders.standaloneSetup(new ServiceController(services))
                .setControllerAdvice(new ManagementProblems()).build();

        mvc.perform(get("/api/services/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("urn:incident-management:problem:internal-error"))
                .andExpect(content().string(not(containsString("internal database diagnostic"))));
    }
}
