package de.dienstplan.rules;

import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The shifts a person can work ("kann nur Früh", "kann nur Nacht", "kann Früh und Spät").
 * Learned from the imported month (M3) as a suggestion; the PDL confirms it. Changing it is possible,
 * but only through the PDL (user decision 2026-11-25).
 *
 * @param shifts    FRUEH, SPAET, NACHT and/or GETEILT
 * @param confirmed true = the PDL confirmed it (hard), false = only learned, the PDL is asked
 */
public record CanOnly(Set<Category> shifts, boolean confirmed) {

    static final Set<Category> SHIFTS = EnumSet.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    public CanOnly {
        if (shifts == null || shifts.isEmpty()) {
            throw new IllegalArgumentException("'Kann nur' needs at least one shift");
        }
        if (!SHIFTS.containsAll(shifts)) {
            throw new IllegalArgumentException("'Kann nur' takes Früh, Spät, Nacht or Geteilt, got " + shifts);
        }
        shifts = Set.copyOf(shifts);
    }

    /** "Früh und Spät", in the order Früh, Spät, Nacht, Geteilt. */
    String label() {
        return SHIFTS.stream().filter(shifts::contains).map(c -> c.label).collect(Collectors.joining(" und "));
    }
}
