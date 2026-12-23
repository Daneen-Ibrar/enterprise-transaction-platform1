package com.enterprise.security;

import com.enterprise.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class CsrfProtectionTest extends AbstractIntegrationTest {

    private static void assertRejected(int status, String context) {
        if (status >= 200 && status < 300) {
            throw new AssertionError(context + ": expected non-2xx, got " + status);
        }
    }

    @Test
    @WithMockUser(username = "admin@test.com", roles = "SUPER_ADMIN")
    void adminPostWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/admin/users/revoke/1"))
                .andExpect(r -> assertRejected(r.getResponse().getStatus(), "admin POST without CSRF"));
    }

    @Test
    @WithMockUser(username = "admin@test.com", roles = "SUPER_ADMIN")
    void featureToggleWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/admin/features/1/toggle"))
                .andExpect(r -> assertRejected(r.getResponse().getStatus(), "feature toggle without CSRF"));
    }

    @Test
    @WithMockUser(username = "customer@test.com", roles = "CUSTOMER")
    void impersonationPostWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/admin/users/impersonate")
                        .param("username", "victim@test.com"))
                .andExpect(r -> assertRejected(r.getResponse().getStatus(), "impersonation POST without CSRF"));
    }

    @Test
    void impersonationGetIsNotAllowed() throws Exception {
        mockMvc.perform(get("/admin/users/impersonate")
                        .param("username", "victim@test.com"))
                .andExpect(r -> assertRejected(r.getResponse().getStatus(), "impersonation via GET"));
    }

    @Test
    void openEmailRelayIsNotPublic() throws Exception {
        mockMvc.perform(post("/test/email")
                        .param("to", "victim@example.com"))
                .andExpect(r -> assertRejected(r.getResponse().getStatus(), "open email relay"));
    }
}