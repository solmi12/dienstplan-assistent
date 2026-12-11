package de.dienstplan.auth;

import java.util.List;

import de.dienstplan.logins.LoginService;
import de.dienstplan.tenant.CurrentHome;
import de.dienstplan.tenant.CurrentHome.HomeInfo;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Returns who is logged in, taken from the validated token; remembers the name for the PDL's login list. */
@RestController
public class MeController {

    /**
     * home is null for users without a home (the provider's Admin, or a login not linked yet). userId = the Keycloak
     * user id ("sub"): a login without a home gives it to the Admin, who links it (/api/admin/homes).
     */
    public record MeResponse(String userId, String username, String name, String email, List<String> roles, HomeInfo home,
                             boolean canEditPlan) {}

    private final CurrentHome currentHome;
    private final LoginService logins;

    public MeController(CurrentHome currentHome, LoginService logins) {
        this.currentHome = currentHome;
        this.logins = logins;
    }

    @GetMapping("/api/me")
    public MeResponse me(JwtAuthenticationToken auth) {
        var jwt = auth.getToken();
        List<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .toList();
        String name = jwt.getClaimAsString("name");
        logins.rememberName(jwt.getSubject(), name != null ? name : jwt.getClaimAsString("preferred_username"));
        // canEditPlan: may open months and set entries (PDL always, WBL when the PDL allowed it)
        boolean canEditPlan = roles.contains("PDL") || (roles.contains("WBL") && logins.currentUserCanEditPlan());
        return new MeResponse(jwt.getSubject(), auth.getName(), name, jwt.getClaimAsString("email"), roles,
                currentHome.get().orElse(null), canEditPlan);
    }
}
