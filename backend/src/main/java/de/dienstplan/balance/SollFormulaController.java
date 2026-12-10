package de.dienstplan.balance;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/soll-formula")
class SollFormulaController {

    private final SollFormulaService service;

    SollFormulaController(SollFormulaService service) {
        this.service = service;
    }

    /** The confirmed formulas (Std./Woche and Std./Jahr) valid on ?date= (default today). */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    SollFormulaDtos.Current current(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.current(date == null ? LocalDate.now() : date);
    }

    /** Which formula gives the Soll values of the imported months (read-only; the PDL confirms with PUT). */
    @GetMapping("/suggestion")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    SollFormulaDtos.Suggestion suggestion() {
        return service.suggestion();
    }

    /** The PDL confirms the formula of a period (WOCHE or JAHR) from validFrom on. */
    @PutMapping("/{period}")
    @PreAuthorize("hasRole('PDL')")
    SollFormulaDtos.Confirmed set(@PathVariable String period, @RequestBody SollFormulaDtos.Request request) {
        return service.set(period, request);
    }
}
