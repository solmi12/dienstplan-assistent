package de.dienstplan.importer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.tenant.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The layouts the app saved from the PDL's imports (import of any layout, step C): list, rename, delete. Only the
 * PDL; every change is in the audit log (entity import_layout).
 */
@RestController
@RequestMapping("/api/import-layouts")
class ImportLayoutController {

    private final ImportLayoutStore layouts;

    ImportLayoutController(ImportLayoutStore layouts) {
        this.layouts = layouts;
    }

    /**
     * A saved layout.
     *
     * @param valid false = no longer complete: never tried on a file; the PDL may delete it
     */
    record ImportLayoutDto(UUID id, String name, LayoutDto layout, boolean valid, Instant createdAt,
                           Instant lastUsedAt) {

        static ImportLayoutDto of(ImportLayoutStore.Listed l) {
            return new ImportLayoutDto(l.id(), l.name(), l.layout(), l.valid(), l.createdAt(), l.lastUsedAt());
        }
    }

    record RenameRequest(@NotBlank(message = "Name fehlt")
                         @Size(max = ImportLayoutStore.MAX_NAME, message = "Name: höchstens 200 Zeichen") String name) {
    }

    /** Most recently used first (the order the app tries them in). */
    @GetMapping
    @PreAuthorize("hasRole('PDL')")
    List<ImportLayoutDto> list() {
        return layouts.list(home()).stream().map(ImportLayoutDto::of).toList();
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('PDL')")
    ImportLayoutDto rename(@PathVariable UUID id, @Valid @RequestBody RenameRequest request) {
        return ImportLayoutDto.of(layouts.rename(home(), id, request.name()));
    }

    /** The next file of that kind is asked again; imports already read with it stay. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('PDL')")
    void delete(@PathVariable UUID id) {
        layouts.delete(home(), id);
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }
}
