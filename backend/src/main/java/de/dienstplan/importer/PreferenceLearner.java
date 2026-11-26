package de.dienstplan.importer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.dienstplan.employees.PreferenceType;
import de.dienstplan.employees.ShiftKind;

/**
 * Learns "kann nur" / "lieber" from how often a person worked each kind of care shift (user decision
 * 2026-11-27). Pure: no database.
 *
 * <p>Kinds are taken most worked first; kinds worked equally often are taken together (a tie is never
 * split). The fewest kinds that together reach onlyPercent give ONLY; otherwise the fewest that reach likesPercent give LIKES.
 * If that needs all four kinds, there is no restriction and nothing is suggested. With fewer than
 * minShifts care shifts (if set) nothing is suggested.
 */
final class PreferenceLearner {

    /** @param percent share of the suggested kinds among all care shifts, rounded down */
    record Suggestion(PreferenceType type, Set<ShiftKind> shifts, int percent, int shiftCount) {
    }

    private final int onlyPercent;
    private final int likesPercent;
    private final Integer minShifts;

    /** @param minShifts null = no minimum */
    PreferenceLearner(int onlyPercent, int likesPercent, Integer minShifts) {
        this.onlyPercent = onlyPercent;
        this.likesPercent = likesPercent;
        this.minShifts = minShifts;
    }

    /** @return null = no suggestion */
    Suggestion learn(Map<ShiftKind, Integer> counts) {
        int total = counts.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0 || minShifts != null && total < minShifts) {
            return null;
        }
        Map<ShiftKind, Integer> all = new EnumMap<>(ShiftKind.class);
        for (ShiftKind kind : ShiftKind.values()) {
            all.put(kind, counts.getOrDefault(kind, 0));
        }
        List<ShiftKind> order = new ArrayList<>(all.keySet());
        order.sort(Comparator.comparing((ShiftKind k) -> all.get(k)).reversed());

        Suggestion only = reach(order, all, total, onlyPercent, PreferenceType.ONLY);
        if (only != null) {
            return only;
        }
        return reach(order, all, total, likesPercent, PreferenceType.LIKES);
    }

    /**
     * The fewest kinds (most worked first) whose share is at least {@code percent}; null if that needs all
     * four. Kinds worked equally often are taken together, so a tie is never split by chance.
     */
    private static Suggestion reach(List<ShiftKind> order, Map<ShiftKind, Integer> counts, int total, int percent,
                                    PreferenceType type) {
        Set<ShiftKind> taken = EnumSet.noneOf(ShiftKind.class);
        int sum = 0;
        int i = 0;
        while (i < order.size() && counts.get(order.get(i)) > 0) {
            int count = counts.get(order.get(i));
            while (i < order.size() && counts.get(order.get(i)) == count) { // the whole tie group
                taken.add(order.get(i));
                sum += count;
                i++;
            }
            if (sum * 100L >= (long) percent * total) {
                return taken.size() == ShiftKind.values().length ? null
                        : new Suggestion(type, taken, (int) (sum * 100L / total), total);
            }
        }
        return null;
    }
}
