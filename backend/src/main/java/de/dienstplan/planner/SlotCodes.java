package de.dienstplan.planner;

import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;

/**
 * Which code fills a slot (coordinator choice 2026-11-30, may change after the user's answer, so it lives
 * only here): per shift kind and group the code the home used MOST in its imported months. Fachkraft
 * places take the Fachkräfte's most used code, Helfer places the Helfer's and Azubis'. Equal counts: the
 * alphabetically first code. Nothing is invented: without imports there is no code (the PDL is told).
 */
public final class SlotCodes {

    static final Set<Category> SHIFTS = EnumSet.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    /** Kind and group of a place. */
    public record Key(Category kind, SlotGroup group) {
    }

    private SlotCodes() {
    }

    /** @param imported the entries of the imported months (any number of months) */
    public static Map<Key, String> mostUsed(Collection<Assignment> imported) {
        Map<Key, Map<String, Integer>> counts = new HashMap<>();
        for (Assignment a : imported) {
            SlotGroup group = SlotGroup.of(a.employee().qualification());
            if (group == null || !a.code().countsForCare() || !a.code().isWorkingTime() || !SHIFTS.contains(a.code().category())) {
                continue;
            }
            counts.computeIfAbsent(new Key(a.code().category(), group), k -> new HashMap<>()).merge(a.code().code(), 1, Integer::sum);
        }
        Map<Key, String> result = new HashMap<>();
        counts.forEach((key, byCode) -> result.put(key, byCode.entrySet().stream()
                .max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .orElseThrow().getKey()));
        return result;
    }
}
