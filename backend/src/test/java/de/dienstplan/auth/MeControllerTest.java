package de.dienstplan.auth;

import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import de.dienstplan.logins.LoginService;
import de.dienstplan.tenant.CurrentHome;
import de.dienstplan.tenant.HomeLookup;

@WebMvcTest(MeController.class)
@Import(SecurityConfig.class)
class MeControllerTest {

    @Autowired
    MockMvc mvc;

    // Real decoder would contact Keycloak; jwt() below bypasses decoding anyway.
    @MockitoBean
    JwtDecoder jwtDecoder;

    // No database in this web-only test: the home parts are mocked (real ones: TenantIntegrationTest).
    @MockitoBean
    HomeLookup homeLookup;

    @MockitoBean
    CurrentHome currentHome;

    @MockitoBean
    LoginService logins;

    @Test
    void withoutTokenReturns401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void withTokenReturnsUserAndRoles() throws Exception {
        when(currentHome.get()).thenReturn(Optional.of(
                new CurrentHome.HomeInfo(UUID.fromString("a0000000-0000-4000-8000-000000000001"), "Testhaus")));

        mvc.perform(get("/api/me").with(jwt()
                        .jwt(j -> j.subject("pdl.test")
                                .claim("name", "Test PDL")
                                .claim("email", "pdl.test@example.com")
                                .claim("realm_access", Map.of("roles", List.of("PDL", "offline_access"))))
                        .authorities(new KeycloakRealmRoleConverter())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("pdl.test"))
                .andExpect(jsonPath("$.name").value("Test PDL"))
                .andExpect(jsonPath("$.email").value("pdl.test@example.com"))
                .andExpect(jsonPath("$.roles", contains("PDL")))
                .andExpect(jsonPath("$.home.name").value("Testhaus"))
                .andExpect(jsonPath("$.canEditPlan").value(true));
    }

    @Test
    void corsPreflightAllowedForAngularApp() throws Exception {
        mvc.perform(options("/api/me")
                        .header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
    }

    @Test
    void corsPreflightRejectedForUnknownOrigin() throws Exception {
        mvc.perform(options("/api/me")
                        .header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
