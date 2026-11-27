package de.dienstplan.rulecheck;

import java.time.LocalDate;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Staffing per station and shift, valid from a date. Reading: PDL and WBL. Changing: only PDL. */
@RestController
@RequestMapping("/api/staffing-requirements")
class StaffingController {

    private final StaffingService service;
    private final ImportSuggestionService suggestions;

    StaffingController(StaffingService service, ImportSuggestionService suggestions) {
        this.service = service;
        this.suggestions = suggestions;
    }

    /**
     * Suggestion from all imported months for the whole home: minimum = lowest, "better" = highest count
     * seen per shift. Saves nothing; the PDL confirms with PUT.
     */
    @GetMapping("/suggestion")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    ImportSuggestionService.StaffingSuggestionDto suggestion() {
        return suggestions.staffing();
    }

    /** The list valid on {@code date} (default: today); lines sorted by station (all-stations lines last), shift. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    StaffingListDto list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.validOn(date != null ? date : LocalDate.now());
    }

    /** Replaces the list from request.validFrom on. Returns the saved list (with new ids). */
    @PutMapping
    @PreAuthorize("hasRole('PDL')")
    StaffingListDto replace(@Valid @RequestBody StaffingRequest request) {
        return service.replace(request);
    }
}
