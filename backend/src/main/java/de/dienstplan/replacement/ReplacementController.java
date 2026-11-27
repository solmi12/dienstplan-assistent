package de.dienstplan.replacement;

import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Ersatz finden. Only the PDL (for now everyone using the app acts as PDL, user decision 2026-11-27). */
@RestController
@RequestMapping("/api/replacements")
class ReplacementController {

    private final ReplacementService service;

    ReplacementController(ReplacementService service) {
        this.service = service;
    }

    /** Ranked replacements for each day; nothing is saved. */
    @PostMapping
    @PreAuthorize("hasRole('PDL')")
    ReplacementResponse find(@Valid @RequestBody ReplacementRequest request) {
        return service.find(request);
    }
}
