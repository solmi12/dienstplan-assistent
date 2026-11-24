package de.dienstplan.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class KeycloakRealmRoleConverterTest {

    private final KeycloakRealmRoleConverter converter = new KeycloakRealmRoleConverter();

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("t").header("alg", "none").subject("user-id");
    }

    private List<String> authorities(Jwt jwt) {
        return converter.convert(jwt).stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void mapsAppRolesToSpringRoles() {
        Jwt jwt = token().claim("realm_access", Map.of("roles", List.of("PDL", "WBL"))).build();
        assertThat(authorities(jwt)).containsExactly("ROLE_PDL", "ROLE_WBL");
    }

    @Test
    void ignoresKeycloakBuiltInRoles() {
        Jwt jwt = token().claim("realm_access",
                Map.of("roles", List.of("offline_access", "uma_authorization", "default-roles-dienstplan", "MITARBEITER"))).build();
        assertThat(authorities(jwt)).containsExactly("ROLE_MITARBEITER");
    }

    @Test
    void noRealmAccessClaimMeansNoRoles() {
        assertThat(authorities(token().build())).isEmpty();
    }

    @Test
    void malformedRealmAccessMeansNoRoles() {
        assertThat(authorities(token().claim("realm_access", "not-a-map").build())).isEmpty();
        assertThat(authorities(token().claim("realm_access", Map.of("roles", "PDL")).build())).isEmpty();
    }
}
