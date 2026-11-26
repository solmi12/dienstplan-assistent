package de.dienstplan.employees;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

/** The PDL sets (or confirms) a "kann nur" / "lieber". To remove it: DELETE. */
public record ShiftPreferenceRequest(
        @NotEmpty(message = "Mindestens eine Schicht wählen (oder „Kann nur“ entfernen)") List<ShiftKind> shifts) {
}
