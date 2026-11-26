package de.dienstplan.employees;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** "Kann nur" (/can-only) and "lieber" (/likes): reading for PDL and WBL, changing only for the PDL. */
@RestController
class ShiftPreferenceController {

    private final ShiftPreferenceService service;

    ShiftPreferenceController(ShiftPreferenceService service) {
        this.service = service;
    }

    /** @param unconfirmed true = only the suggestions the PDL still has to confirm */
    @GetMapping("/api/can-only")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<ShiftPreferenceDto> canOnly(@RequestParam(defaultValue = "false") boolean unconfirmed) {
        return service.list(PreferenceType.ONLY, unconfirmed);
    }

    /** Sets or confirms (send the suggestion's shifts): confirmed afterwards. */
    @PutMapping("/api/employees/{id}/can-only")
    @PreAuthorize("hasRole('PDL')")
    ShiftPreferenceDto setCanOnly(@PathVariable UUID id, @Valid @RequestBody ShiftPreferenceRequest request) {
        return service.set(PreferenceType.ONLY, id, EnumSet.copyOf(request.shifts()));
    }

    @DeleteMapping("/api/employees/{id}/can-only")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PDL')")
    void removeCanOnly(@PathVariable UUID id) {
        service.remove(PreferenceType.ONLY, id);
    }

    @GetMapping("/api/likes")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<ShiftPreferenceDto> likes(@RequestParam(defaultValue = "false") boolean unconfirmed) {
        return service.list(PreferenceType.LIKES, unconfirmed);
    }

    @PutMapping("/api/employees/{id}/likes")
    @PreAuthorize("hasRole('PDL')")
    ShiftPreferenceDto setLikes(@PathVariable UUID id, @Valid @RequestBody ShiftPreferenceRequest request) {
        return service.set(PreferenceType.LIKES, id, EnumSet.copyOf(request.shifts()));
    }

    @DeleteMapping("/api/employees/{id}/likes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PDL')")
    void removeLikes(@PathVariable UUID id) {
        service.remove(PreferenceType.LIKES, id);
    }
}
