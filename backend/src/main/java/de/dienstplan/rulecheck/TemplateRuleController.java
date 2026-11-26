package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Rule templates and the rules the PDL added from them. Reading: PDL and WBL. Changing: only PDL. */
@RestController
class TemplateRuleController {

    private final TemplateRuleService service;

    TemplateRuleController(TemplateRuleService service) {
        this.service = service;
    }

    /** The templates, with suggestions from the project plan where it gives them. */
    @GetMapping("/api/rule-templates")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<TemplateRuleDtos.TemplateDto> templates() {
        return service.templates();
    }

    /** The added rules valid on {@code date} (default: today). */
    @GetMapping("/api/template-rules")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<TemplateRuleDtos.RuleDto> rules(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.validOn(date != null ? date : LocalDate.now());
    }

    @PostMapping("/api/template-rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    TemplateRuleDtos.RuleDto create(@Valid @RequestBody TemplateRuleDtos.RuleRequest request) {
        return service.create(request);
    }

    /** Changes a rule from {@code validFrom} on; the version before ends the day before. */
    @PutMapping("/api/template-rules/{id}")
    @PreAuthorize("hasRole('PDL')")
    TemplateRuleDtos.RuleDto change(@PathVariable UUID id, @Valid @RequestBody TemplateRuleDtos.RuleRequest request) {
        return service.change(id, request);
    }

    /** Ends a rule: it applies until {@code lastDay}. */
    @PostMapping("/api/template-rules/{id}/end")
    @PreAuthorize("hasRole('PDL')")
    TemplateRuleDtos.RuleDto end(@PathVariable UUID id, @Valid @RequestBody TemplateRuleDtos.EndRequest request) {
        return service.end(id, request.lastDay());
    }
}
