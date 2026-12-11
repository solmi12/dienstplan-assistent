package de.dienstplan.schedules;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleDtos.PersonPlan;
import de.dienstplan.schedules.ScheduleDtos.ScheduleSummary;
import de.dienstplan.web.FieldProblemException;

/** Month plans. Reading: PDL and WBL. Creating and editing: PDL ("Plan bearbeiten" for others comes later). */
@RestController
@RequestMapping("/api/schedules")
class ScheduleController {

    /** The PDL, and WBL logins the PDL gave "Plan bearbeiten" (logins module, V22). */
    static final String PLAN_EDITORS = "hasRole('PDL') or (hasRole('WBL') and @planEditors.allowed())";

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
        return service.month(parse(month));
    }

    /** An empty plan (PLANNING) for a month without one; 409 if the month has a plan. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(PLAN_EDITORS)
    MonthPlan create(@Valid @RequestBody CreateScheduleRequest request) {
        return service.create(parse(request.month()));
    }

    /** Sets one code on some days of one person (null code = clear). Returns that person's row. */
    @PutMapping("/{month}/entries")
    @PreAuthorize(PLAN_EDITORS)
    PersonPlan setEntries(@PathVariable String month, @Valid @RequestBody EntriesRequest request) {
        return service.setEntries(parse(month), request);
    }

    private static YearMonth parse(String month) {
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
