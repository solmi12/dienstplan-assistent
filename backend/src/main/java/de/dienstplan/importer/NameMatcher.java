package de.dienstplan.importer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Finds the employee in the app for a name from the Excel. Pure: no database.
 *
 * <ul>
 *   <li>SAME: the name as written (ignoring case and extra spaces) belongs to exactly one employee.</li>
 *   <li>SIMILAR: not the same, but close: umlauts written differently (Müller / Mueller / Muller),
 *       first and last name swapped ("Anna Müller" / "Müller, Anna"), or one or two letters off
 *       (typing error), or the same name twice in the app. The PDL decides; never matched silently.</li>
 *   <li>NEW: nobody close.</li>
 * </ul>
 */
final class NameMatcher {

    /** Typing errors allowed in names of at least this length (shorter names: too many false matches). */
    private static final int MIN_LENGTH_FOR_TYPO = 8;
    private static final int MAX_TYPOS = 2;

    /** @param activeUntil null = open-ended */
    record Known(UUID id, String name, java.time.LocalDate activeFrom, java.time.LocalDate activeUntil) {

        /** A person without a limit (tests). */
        Known(UUID id, String name) {
            this(id, name, java.time.LocalDate.MIN, null);
        }

        boolean isActiveOn(java.time.LocalDate day) {
            return !day.isBefore(activeFrom) && (activeUntil == null || !day.isAfter(activeUntil));
        }
    }

    enum Kind { SAME, SIMILAR, NEW }

    /** @param candidates for SAME exactly one, for SIMILAR one or more, for NEW none */
    record Match(Kind kind, List<Known> candidates) {

        Match {
            candidates = List.copyOf(candidates);
        }
    }

    private final List<Known> employees;

    NameMatcher(List<Known> employees) {
        this.employees = List.copyOf(employees);
    }

    Match match(String name) {
        String plain = plain(name);
        List<Known> same = employees.stream().filter(e -> plain(e.name()).equals(plain)).toList();
        if (same.size() == 1) {
            return new Match(Kind.SAME, same);
        }
        if (same.size() > 1) {
            return new Match(Kind.SIMILAR, same); // same name twice in the app: PDL picks
        }
        String folded = folded(name);
        List<Known> similar = new ArrayList<>();
        for (Known e : employees) {
            String other = folded(e.name());
            if (other.equals(folded) || folded.length() >= MIN_LENGTH_FOR_TYPO
                    && distance(other, folded) <= MAX_TYPOS) {
                similar.add(e);
            }
        }
        return similar.isEmpty() ? new Match(Kind.NEW, List.of()) : new Match(Kind.SIMILAR, similar);
    }

    /** Case and spaces only: "  müller,anna " = "Müller, Anna". */
    static String plain(String name) {
        return name.strip().replaceAll("\\s*,\\s*", ", ").replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
    }

    /**
     * For "close": umlauts and accents folded (ä/ae → a, ß → ss, ş → s), and always in the order
     * "last, first" with the name parts sorted, so "Anna Müller" and "Müller, Anna" fold the same.
     */
    static String folded(String name) {
        String t = plain(name).replace("ä", "a").replace("ö", "o").replace("ü", "u")
                .replace("ae", "a").replace("oe", "o").replace("ue", "u").replace("ß", "ss");
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        List<String> parts = new ArrayList<>(List.of(t.replace(",", " ").strip().split("\\s+")));
        parts.sort(null);
        return String.join(" ", parts);
    }

    /** Levenshtein distance: letters to add, remove or change. */
    static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + change);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }
}
