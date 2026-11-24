package de.dienstplan.tenant;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs after the token check: looks up the logged-in user's home and keeps it for this request.
 * Users without a home (Admin, unlinked logins) get none, so row-level security shows them nothing.
 * Not a @Component on purpose: it is added to the security chain in SecurityConfig, exactly once.
 */
public class TenantFilter extends OncePerRequestFilter {

    private final HomeLookup homeLookup;

    public TenantFilter(HomeLookup homeLookup) {
        this.homeLookup = homeLookup;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof JwtAuthenticationToken token) {
                keycloakId(token.getToken().getSubject())
                        .flatMap(homeLookup::homeOf)
                        .ifPresent(TenantContext::set);
            }
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear(); // threads are reused for the next request
        }
    }

    private static Optional<UUID> keycloakId(String subject) {
        try {
            return Optional.of(UUID.fromString(subject));
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }
}
