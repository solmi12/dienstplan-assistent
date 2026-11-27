package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Rule catalogue settings. Reading: PDL and WBL. Changing: only PDL. */
@RestController
@RequestMapping("/api/rule-settings")
class RuleSettingsController {

    private final RuleSettingsService service;
    private final ImportSuggestionService suggestions;

    RuleSettingsController(RuleSettingsService service, ImportSuggestionService suggestions) {
        this.service = service;
        this.suggestions = suggestions;
    }

    /**
     * Suggestion for minShifts of PREFERENCE_LEARNING from all imported months (average care shifts per
     * person and month, rounded down). Saves nothing; the PDL confirms with PUT /PREFERENCE_LEARNING.
     */
    @GetMapping("/PREFERENCE_LEARNING/suggestion")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    ImportSuggestionService.MinShiftsSuggestionDto minShiftsSuggestion() {
        return suggestions.minShifts();
    }

    /** Every rule type as valid on {@code date} (default: today); defaults where nothing is saved. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<RuleSettingDto> settings(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.validOn(date != null ? date : LocalDate.now());
    }

    /** Changes one rule type from {@code validFrom} on. The setting before ends the day before. */
    @PutMapping("/{type}")
    @PreAuthorize("hasRole('PDL')")
    RuleSettingDto change(@PathVariable String type, @Valid @RequestBody RuleSettingRequest request) {
        return service.change(type, request);
    }
}
