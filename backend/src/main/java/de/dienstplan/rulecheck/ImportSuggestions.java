package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.StaffCount;

/**
 * Suggestions learned from the imported months (user decision 2026-11-27), pure. Nothing is saved: the
 * PDL confirms through the normal staffing and rule-setting pages.
 * <ul>
 *   <li>Staffing for the WHOLE home (no station split): per day and shift (Früh, Spät, Nacht, Geteilt) the
 *       Fachkräfte and Helfer who worked, counted like the staffing rules ({@link StaffCount}). Minimum =
 *       lowest count seen, "better" = highest count seen, over every day of all imported months; Fachkräfte
 *       and Helfer each on their own. A shift nobody counting worked in any month gets no suggestion; a
 *       shift worked only on some days has minimum 0.</li>
 *   <li>minShifts = average number of care shifts (Früh/Spät/Nacht/Geteilt, as the "kann nur" learning counts
 *       them) per person and imported month, rounded down; only people with at least one care shift in that
 *       month count.</li>
 * </ul>
 */
final class ImportSuggestions {

    /**
     * One imported month.
     *
     * @param azubiCountsAsHelfer the Azubi switch as valid in that month
     */
    record Month(YearMonth month, List<Assignment> entries, boolean azubiCountsAsHelfer) {
    }

    record StaffingSuggestion(Category category, int minFachkraft, int minHelfer, int idealFachkraft, int idealHelfer) {
    }

    private static final List<Category> SHIFTS = List.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    private ImportSuggestions() {
    }

    /** In the order Früh, Spät, Nacht, Geteilt; empty without imports. */
    static List<StaffingSuggestion> staffing(List<Month> months) {
        List<StaffingSuggestion> result = new ArrayList<>();
        for (Category shift : SHIFTS) {
            List<StaffCount> counts = new ArrayList<>();
            for (Month m : months) {
                for (LocalDate day = m.month().atDay(1); !day.isAfter(m.month().atEndOfMonth()); day = day.plusDays(1)) {
                    counts.add(StaffCount.of(m.entries(), day, shift, null, m.azubiCountsAsHelfer()));
                }
            }
            if (counts.stream().allMatch(c -> c.fachkraft() + c.helfer() == 0)) {
                continue;
            }
            result.add(new StaffingSuggestion(shift,
                    counts.stream().mapToInt(StaffCount::fachkraft).min().orElseThrow(),
                    counts.stream().mapToInt(StaffCount::helfer).min().orElseThrow(),
                    counts.stream().mapToInt(StaffCount::fachkraft).max().orElseThrow(),
                    counts.stream().mapToInt(StaffCount::helfer).max().orElseThrow()));
        }
        return result;
    }

    /** null without any care shift in the imports. */
    static Integer minShifts(List<Month> months) {
        Map<List<Object>, Integer> perPersonAndMonth = new HashMap<>();
        for (Month m : months) {
            for (Assignment a : m.entries()) {
                if (SHIFTS.contains(a.code().category())) {
                    UUID person = a.employee().id();
                    perPersonAndMonth.merge(List.of(person, m.month()), 1, Integer::sum);
                }
            }
        }
        if (perPersonAndMonth.isEmpty()) {
            return null;
        }
        int total = perPersonAndMonth.values().stream().mapToInt(Integer::intValue).sum();
        return total / perPersonAndMonth.size();
    }
}
