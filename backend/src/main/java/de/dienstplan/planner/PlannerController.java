package de.dienstplan.planner;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
     * Fills the month's open places (minimum staffing) around everything already entered, up to three different
     * ways, and saves them as SUGGESTION variants 1-3 (best first). Takes up to the planner time limit (default 30 s
     * for all three). 404 if the month has no plan yet.
     */
    @PostMapping("/{month}/generate")
    @PreAuthorize("hasRole('PDL')")
    GenerateResponse generate(@PathVariable String month) {
        return service.generate(parse(month));
    }

    /**
     * "Übernehmen" of variant ?variant= (default 1): its new entries go into the month's plan, the suggestion is removed. 404 without
     * plan or suggestion, 409 if the plan changed on a day the suggestion fills (generate again).
     */
    @PostMapping("/{month}/suggestion/accept")
    @PreAuthorize("hasRole('PDL')")
    PlannerService.AcceptResponse accept(@PathVariable String month, @RequestParam(defaultValue = "1") int variant) {
        if (variant < 1 || variant > PlannerService.VARIANTS) {
            throw new FieldProblemException("variant", "Vorschlag 1 bis %d".formatted(PlannerService.VARIANTS));
        }
        return service.accept(parse(month), variant);
    }

    private static YearMonth parse(String month) {
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
