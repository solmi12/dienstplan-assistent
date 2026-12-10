package de.dienstplan.admin;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** First-run setup of homes, for the provider's Admin only. */
@RestController
@RequestMapping("/api/admin/homes")
@PreAuthorize("hasRole('ADMIN')")
class AdminHomeController {

    private final AdminHomeService service;

    AdminHomeController(AdminHomeService service) {
        this.service = service;
    }

    /** Every home with the number of linked logins. */
    @GetMapping
    List<AdminHomeDtos.Home> homes() {
        return service.homes();
    }

    /** A new home and its first PDL (Keycloak user id). 409 if that login already belongs to a home. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AdminHomeDtos.Linked create(@RequestBody AdminHomeDtos.CreateHome request, JwtAuthenticationToken auth) {
        return service.create(request, admin(auth));
    }

    /** Links one more login (PDL, WBL, MITARBEITER) to a home. 404 unknown home, 409 login already linked. */
    @PostMapping("/{homeId}/users")
    @ResponseStatus(HttpStatus.CREATED)
    AdminHomeDtos.Linked link(@PathVariable UUID homeId, @RequestBody AdminHomeDtos.LinkUser request,
                              JwtAuthenticationToken auth) {
        return service.link(homeId, request, admin(auth));
    }

    private static UUID admin(JwtAuthenticationToken auth) {
        return UUID.fromString(auth.getToken().getSubject());
    }
}
