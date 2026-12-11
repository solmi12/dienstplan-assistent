package de.dienstplan.employees;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reading: PDL and WBL (contract hours are personal data, so not every Mitarbeiter).
 * Changing: only role PDL.
 */
@RestController
@RequestMapping("/api/employees")
class EmployeeController {

    private final EmployeeService service;

    EmployeeController(EmployeeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<EmployeeDto> employees(@RequestParam(defaultValue = "false") boolean includeInactive,
                                @RequestParam(required = false) YearMonth month) {
        // ?month=2028-02: everyone active on at least one day of that month (includeInactive is ignored)
        return month != null ? service.activeIn(month) : service.list(includeInactive);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto create(@Valid @RequestBody EmployeeRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto update(@PathVariable UUID id, @Valid @RequestBody EmployeeRequest request) {
        return service.update(id, request);
    }

    /** A new contract from a date; the previous one ends the day before. */
    @PostMapping("/{id}/contracts")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto addContract(@PathVariable UUID id, @Valid @RequestBody ContractRequest request) {
        return service.addContract(id, request);
    }

    /** Only the home station; buildingId null = none. */
    @PutMapping("/{id}/home-station")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto setHomeStation(@PathVariable UUID id, @RequestBody HomeStationRequest request) {
        return service.setHomeStation(id, request);
    }

    /** "Aktiv ab" and "Aktiv bis" together; activeUntil null = open-ended. */
    @PutMapping("/{id}/active-dates")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto setActiveDates(@PathVariable UUID id, @Valid @RequestBody ActiveDatesRequest request) {
        return service.setActiveDates(id, request);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto deactivate(@PathVariable UUID id) {
        return service.deactivate(id);
    }

    /** GDPR Art. 17 for a person who has left: name and personal wishes removed, plan entries kept. Final. */
    @PostMapping("/{id}/anonymize")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto anonymize(@PathVariable UUID id) {
        return service.anonymize(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('PDL')")
    EmployeeDto activate(@PathVariable UUID id) {
        return service.activate(id);
    }
}
