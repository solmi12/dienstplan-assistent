package de.dienstplan.buildings;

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
 * Stations of the home (technical name "building", shown as "Station"). Reading: PDL and WBL.
 * Changing: only PDL. Row-level security keeps other homes out as well.
 */
@RestController
@RequestMapping("/api/buildings")
class BuildingController {

    private final StationService service;

    BuildingController(StationService service) {
        this.service = service;
    }

    /** Sorted by code; inactive stations only with includeInactive=true. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    List<StationDto> stations(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return service.list(includeInactive);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    StationDto create(@Valid @RequestBody StationRequest request) {
        return service.create(request);
    }

    /** New code and/or name. */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PDL')")
    StationDto rename(@PathVariable UUID id, @Valid @RequestBody StationRequest request) {
        return service.rename(id, request);
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasRole('PDL')")
    StationDto deactivate(@PathVariable UUID id) {
        return service.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('PDL')")
    StationDto activate(@PathVariable UUID id) {
        return service.activate(id);
    }
}
