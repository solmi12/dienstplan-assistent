package de.dienstplan.schedules;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import de.dienstplan.schedules.EntryChanges.Change;
import de.dienstplan.schedules.EntryChanges.Problem;
import de.dienstplan.schedules.EntryChanges.Version;

/** January 2027. UR as in the legend; the second F6 version from 15.01. is an invented TEST VALUE. */
class EntryChangesTest {

    static final YearMonth JANUARY = YearMonth.of(2027, 1);
    static final Version UR = version("UR", "2000-01-01", null, true);
    static final Version F6_OLD = version("F6", "2000-01-01", "2027-01-14", true);
    static final Version F6_NEW = version("F6", "2027-01-15", null, true);

    @Test
    void codeOnEveryDayInDateOrderDuplicatesOnce() {
        EntryChanges.Result r = EntryChanges.plan(JANUARY, days("2027-01-12", "2027-01-11", "2027-01-12"), UR, List.of(UR));

        assertThat(r.problems()).isEmpty();
        assertThat(r.changes()).containsExactly(new Change(day("2027-01-11"), UR), new Change(day("2027-01-12"), UR));
    }

    @Test
    void nullClearsTheDays() {
        EntryChanges.Result r = EntryChanges.plan(JANUARY, days("2027-01-11"), null, List.of());

        assertThat(r.changes()).containsExactly(new Change(day("2027-01-11"), null));
    }

    @Test
    void eachDayGetsTheVersionValidThatDay() {
        // the PDL picked the old version; from the 15th the new one applies
        EntryChanges.Result r = EntryChanges.plan(JANUARY, days("2027-01-14", "2027-01-15"), F6_OLD, List.of(F6_OLD, F6_NEW));

        assertThat(r.changes()).containsExactly(new Change(day("2027-01-14"), F6_OLD), new Change(day("2027-01-15"), F6_NEW));
    }

    @Test
    void dayOutsideTheMonthOrWithoutAValidVersionIsNamed() {
        Version retired = version("QB", "2000-01-01", null, false);
        EntryChanges.Result r = EntryChanges.plan(JANUARY, days("2027-01-11", "2027-02-01"), F6_OLD, List.of(F6_OLD));

        assertThat(r.problems()).containsExactly(
                new Problem(1, "01.02.2027 liegt nicht im Januar 2027"));
        assertThat(EntryChanges.plan(JANUARY, days("2027-01-20"), F6_OLD, List.of(F6_OLD)).problems())
                .containsExactly(new Problem(0, "F6 gibt es am 20.01.2027 nicht (mehr)"));
        assertThat(EntryChanges.plan(JANUARY, days("2027-01-20"), retired, List.of(retired)).problems())
                .containsExactly(new Problem(0, "QB gibt es am 20.01.2027 nicht (mehr)"));
    }

    @Test
    void withProblemsNothingIsChanged() {
        EntryChanges.Result r = EntryChanges.plan(JANUARY, days("2027-01-11", "2027-02-01"), UR, List.of(UR));

        assertThat(r.changes()).isEmpty();
        assertThat(r.problems()).hasSize(1);
    }

    private static Version version(String code, String from, String to, boolean active) {
        return new Version(UUID.randomUUID(), code, LocalDate.parse(from), to == null ? null : LocalDate.parse(to), active);
    }

    private static List<LocalDate> days(String... dates) {
        return java.util.Arrays.stream(dates).map(LocalDate::parse).toList();
    }

    private static LocalDate day(String date) {
        return LocalDate.parse(date);
    }
}
