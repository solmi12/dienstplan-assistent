package de.dienstplan.employees;

import java.util.List;
import java.util.UUID;

/**
 * A person's "kann nur" or "lieber" (same shape for both).
 *
 * @param shifts    in the order FRUEH, SPAET, NACHT, GETEILT
 * @param confirmed false = learned from the imported plans, the PDL still has to confirm it
 */
public record ShiftPreferenceDto(UUID employeeId, String name, List<ShiftKind> shifts, boolean confirmed) {
}
