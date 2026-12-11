package de.dienstplan.rulecheck;

import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Checks a plan against the home's rules. PDL and WBL. Changes nothing. */
@RestController
@RequestMapping("/api/rule-check")
class RuleCheckController {

    private final RuleCheckService service;

    RuleCheckController(RuleCheckService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    RuleCheckResponse check(@Valid @RequestBody RuleCheckRequest request) {
        return service.check(request);
    }

    /** Counter row of the plan: same request as the rule check, answer per day and staffing line. */
    @PostMapping("/staffing-count")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    StaffingCountResponse staffingCount(@Valid @RequestBody RuleCheckRequest request) {
        return service.staffingCount(request);
    }
}
