package de.dienstplan.logins;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Only the PDL sees the home's logins and gives "Plan bearbeiten". */
@RestController
@RequestMapping("/api/logins")
class LoginController {

    record PlanPermissionRequest(@NotNull(message = "Bitte ja oder nein angeben") Boolean canEditPlan) {
    }

    private final LoginService service;

    LoginController(LoginService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('PDL')")
    List<LoginDto> logins() {
        return service.list();
    }

    @PutMapping("/{id}/plan-permission")
    @PreAuthorize("hasRole('PDL')")
    LoginDto setPlanPermission(@PathVariable UUID id, @Valid @RequestBody PlanPermissionRequest request) {
        return service.setPlanPermission(id, request.canEditPlan());
    }
}
