package de.dienstplan.schedules;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.ScheduleSummary;
import de.dienstplan.web.FieldProblemException;

/** Saved month plans, read-only: PDL and WBL. */
@RestController
@RequestMapping("/api/schedules")
class ScheduleController {

    private final ScheduleService service;

    ScheduleController(ScheduleService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<ScheduleSummary> list() {
        return service.list();
    }

    /** @param month e.g. 2026-12 */
    @GetMapping("/{month}")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    MonthPlan month(@PathVariable String month) {
        try {
            return service.month(YearMonth.parse(month));
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
