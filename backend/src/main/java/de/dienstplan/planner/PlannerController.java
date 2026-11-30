package de.dienstplan.planner;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.dienstplan.web.FieldProblemException;

@RestController
@RequestMapping("/api/schedules")
class PlannerController {

    private final PlannerService service;

    PlannerController(PlannerService service) {
        this.service = service;
    }

    /**
     * Fills the month's open places (minimum staffing) around everything already entered and saves the result
     * as a SUGGESTION. Takes up to the planner time limit (default 30 s). 404 if the month has no plan yet.
     */
    @PostMapping("/{month}/generate")
    @PreAuthorize("hasRole('PDL')")
    GenerateResponse generate(@PathVariable String month) {
        return service.generate(parse(month));
    }

    private static YearMonth parse(String month) {
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
