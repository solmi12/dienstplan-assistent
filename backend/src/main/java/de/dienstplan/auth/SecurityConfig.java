package de.dienstplan.auth;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import de.dienstplan.tenant.HomeLookup;
import de.dienstplan.tenant.TenantFilter;

/**
 * The backend is an OAuth2 resource server: every request to /api/** must carry a
 * Keycloak access token ("Authorization: Bearer ..."). Spring checks signature, expiry,
 * issuer and audience (configured in application.yml).
 */
@Configuration
@EnableMethodSecurity // allows @PreAuthorize("hasRole('PDL')") on endpoints
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, HomeLookup homeLookup) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                // After the token is checked: find the user's home for row-level security.
                .addFilterAfter(new TenantFilter(homeLookup), BearerTokenAuthenticationFilter.class)
                // Let the Angular app (other origin, e.g. localhost:4200) call the API from the browser.
                .cors(Customizer.withDefaults())
                // No server-side sessions: each request is authenticated by its token alone.
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // CSRF protects cookie-based logins; a bearer token is not sent automatically by the browser.
                .csrf(csrf -> csrf.disable());
        return http.build();
    }

    /** Browser origins allowed to call /api/**, e.g. the Angular app. Bearer tokens only, no cookies. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${dienstplan.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(allowedOrigins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakRealmRoleConverter());
        converter.setPrincipalClaimName("preferred_username");
        return converter;
    }
}
