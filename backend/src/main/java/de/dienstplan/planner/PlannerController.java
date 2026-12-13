package de.dienstplan.planner;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.web.FieldProblemException;

@RestController
@RequestMapping("/api/schedules")
class PlannerController {

    private final PlannerService service;
    private final PlannerJobs jobs;

    PlannerController(PlannerService service, PlannerJobs jobs) {
        this.service = service;
        this.jobs = jobs;
    }

    /**
     * Starts "Plan vorschlagen" in the background: 202 with the new job, or 200 with the job of this month that is
     * still running. Ask GET .../generate-job for progress and result.
     */
    @PostMapping("/{month}/generate-job")
    @PreAuthorize("hasRole('PDL')")
    ResponseEntity<PlannerJobs.View> startJob(@PathVariable String month) {
        PlannerJobs.Start start = jobs.start(parse(month));
        return ResponseEntity.status(start.started() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(start.job());
    }

    /**
     * The month's latest job: status RUNNING (run 1-3, percent), DONE (result = the answer of POST .../generate) or
     * FAILED (error {status, detail}). 404 if none was started since the app started.
     */
    @GetMapping("/{month}/generate-job")
    @PreAuthorize("hasRole('PDL')")
    PlannerJobs.View job(@PathVariable String month) {
        YearMonth parsed = parse(month);
        return jobs.latest(parsed).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Für diesen Monat läuft kein Vorschlag – bitte „Plan vorschlagen“ starten"));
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
