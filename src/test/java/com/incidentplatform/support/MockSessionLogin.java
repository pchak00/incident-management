package com.incidentplatform.support;

import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class MockSessionLogin {
    private MockSessionLogin() {}

    public static MockHttpSession login(MockMvc mvc, TestAccounts.Login login) throws Exception {
        var result = mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(APPLICATION_FORM_URLENCODED)
                        .param("email", login.email()).param("password", login.password()))
                .andExpect(status().isNoContent()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    public static MockHttpServletRequestBuilder as(MockHttpSession session, MockHttpServletRequestBuilder request) {
        return request.session(session).with(csrf().asHeader());
    }
}
