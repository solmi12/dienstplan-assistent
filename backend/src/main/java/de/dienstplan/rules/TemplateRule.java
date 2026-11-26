package de.dienstplan.rules;

import java.time.DayOfWeek;
import java.util.Set;
import java.util.UUID;

/**
 * A rule the PDL added from a template ("Regelvorlage"), as often as she wants, each with her own numbers.
 * Every one applies to everybody, or only to one person ({@link #employeeId()} not null).
 * Hard or soft is the PDL's choice. The violation's rule type is the template name, e.g. MAX_DAYS_IN_ROW.
 */
public sealed interface TemplateRule {

    /** The saved rule (to show which one is broken); may be null in tests. */
    UUID id();

    /** Only this person, or null = everybody. */
    UUID employeeId();

    Strength strength();

    default String template() {
        return switch (this) {
            case MaxDaysInRow r -> "MAX_DAYS_IN_ROW";
            case MaxNightsInRow r -> "MAX_NIGHTS_IN_ROW";
            case MaxWeekendsPerMonth r -> "MAX_WEEKENDS_PER_MONTH";
            case NeverOnWeekdays r -> "NEVER_ON_WEEKDAYS";
            case NotNextDay r -> "NOT_NEXT_DAY";
            case FreeDaysAfterNights r -> "FREE_DAYS_AFTER_NIGHTS";
        };
    }

    default boolean appliesTo(Employee e) {
        return employeeId() == null || employeeId().equals(e.id());
    }

    private static void atLeast(int value, int min, String what) {
        if (value < min) {
            throw new IllegalArgumentException(what + " must be at least " + min + ", got " + value);
        }
    }

    /** At most {@code days} working days in a row. */
    record MaxDaysInRow(UUID id, UUID employeeId, Strength strength, int days) implements TemplateRule {
        public MaxDaysInRow {
            atLeast(days, 1, "days");
        }
    }

    /** At most {@code nights} night shifts in a row (a night counts on the day it starts). */
    record MaxNightsInRow(UUID id, UUID employeeId, Strength strength, int nights) implements TemplateRule {
        public MaxNightsInRow {
            atLeast(nights, 1, "nights");
        }
    }

    /**
     * At most {@code weekends} worked weekends per calendar month. A weekend = Saturday and the Sunday
     * after it; it is worked if the person works on either day; it belongs to the month of its Saturday.
     */
    record MaxWeekendsPerMonth(UUID id, UUID employeeId, Strength strength, int weekends) implements TemplateRule {
        public MaxWeekendsPerMonth {
            atLeast(weekends, 0, "weekends");
        }
    }

    /** No work on these weekdays (e.g. never on Wednesday). Usually for one person. */
    record NeverOnWeekdays(UUID id, UUID employeeId, Strength strength, Set<DayOfWeek> weekdays) implements TemplateRule {
        public NeverOnWeekdays {
            if (weekdays == null || weekdays.isEmpty()) {
                throw new IllegalArgumentException("At least one weekday");
            }
            weekdays = Set.copyOf(weekdays);
        }
    }

    /** After a shift of category {@code after}, no shift of category {@code next} on the following day. */
    record NotNextDay(UUID id, UUID employeeId, Strength strength, Category after, Category next) implements TemplateRule {
        public NotNextDay {
            if (!CanOnly.SHIFTS.contains(after) || !CanOnly.SHIFTS.contains(next)) {
                throw new IllegalArgumentException("Only Früh, Spät, Nacht or Geteilt: " + after + ", " + next);
            }
        }
    }

    /**
     * After the last night of a row of nights, at least {@code days} days without work before the next
     * shift. The day the last night ends counts as a free day if no shift starts on it.
     */
    record FreeDaysAfterNights(UUID id, UUID employeeId, Strength strength, int days) implements TemplateRule {
        public FreeDaysAfterNights {
            atLeast(days, 1, "days");
        }
    }
}
