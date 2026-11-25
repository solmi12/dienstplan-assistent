package de.dienstplan.rulecheck;

import java.util.List;

import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Minimum staffing per building, weekday and shift. Reading: PDL and WBL. Changing: only PDL. */
@RestController
@RequestMapping("/api/staffing-requirements")
class StaffingController {

    private final StaffingService service;

    StaffingController(StaffingService service) {
        this.service = service;
    }

    /** Sorted by building (all-buildings lines last), weekday, shift. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<StaffingDto> list() {
        return service.list();
    }

    /** Replaces the whole list. Returns the saved list (with new ids). */
    @PutMapping
    @PreAuthorize("hasRole('PDL')")
    List<StaffingDto> replace(@Valid @RequestBody StaffingRequest request) {
        return service.replace(request);
    }
}
