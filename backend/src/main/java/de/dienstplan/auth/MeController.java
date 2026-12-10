package de.dienstplan.auth;

import java.util.List;

import de.dienstplan.tenant.CurrentHome;
import de.dienstplan.tenant.CurrentHome.HomeInfo;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Returns who is logged in, taken from the validated token. Proves login works end to end. */
@RestController
public class MeController {

    /**
     * home is null for users without a home (the provider's Admin, or a login not linked yet). userId = the Keycloak
     * user id ("sub"): a login without a home gives it to the Admin, who links it (/api/admin/homes).
     */
    public record MeResponse(String userId, String username, String name, String email, List<String> roles, HomeInfo home) {}

    private final CurrentHome currentHome;

    public MeController(CurrentHome currentHome) {
        this.currentHome = currentHome;
    }

    @GetMapping("/api/me")
    public MeResponse me(JwtAuthenticationToken auth) {
        var jwt = auth.getToken();
        List<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .toList();
        return new MeResponse(jwt.getSubject(), auth.getName(), jwt.getClaimAsString("name"), jwt.getClaimAsString("email"), roles,
                currentHome.get().orElse(null));
    }
}
