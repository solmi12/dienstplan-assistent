package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Reading: every logged-in user of a home. Changing: only role PDL (care manager and deputy). */
@RestController
@RequestMapping("/api/shift-codes")
class ShiftCodeController {

    record CategoryDto(String name, String label) {
    }

    private final ShiftCodeService service;

    ShiftCodeController(ShiftCodeService service) {
        this.service = service;
    }

    /** The legend valid on {@code date} (default: today). Retired codes only with includeRetired=true. */
    @GetMapping
    List<ShiftCodeDto> shiftCodes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "false") boolean includeRetired) {
        return service.validOn(date != null ? date : LocalDate.now(), includeRetired);
    }

    /** All categories, for the form. */
    @GetMapping("/categories")
    List<CategoryDto> categories() {
        return Arrays.stream(ShiftCategory.values()).map(c -> new CategoryDto(c.name(), c.label)).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    ShiftCodeDto create(@Valid @RequestBody ShiftCodeRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PDL')")
    ShiftCodeDto update(@PathVariable UUID id, @Valid @RequestBody ShiftCodeRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/retire")
    @PreAuthorize("hasRole('PDL')")
    ShiftCodeDto retire(@PathVariable UUID id) {
        return service.retire(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('PDL')")
    ShiftCodeDto activate(@PathVariable UUID id) {
        return service.activate(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PDL')")
    void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
