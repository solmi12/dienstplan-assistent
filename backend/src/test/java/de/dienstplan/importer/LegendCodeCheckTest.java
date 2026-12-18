package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.LegendCodeCheck.Result;
import de.dienstplan.importer.LegendCodeCheck.Suggestion;
import de.dienstplan.importer.PlanPictureReader.LegendCode;
import de.dienstplan.shiftcodes.ShiftCategory;

/** Made-up codes and legend lines only (fake data). */
class LegendCodeCheckTest {

    private static LegendCode work(String code, String start, String end) {
        return new LegendCode(code, "Testdienst " + code, start, end, "WORK", "7,50", false,
                code + " Testdienst " + start + "-" + end);
    }

    private static Result check(List<LegendCode> found, Set<String> unknown, Set<String> existing) {
        return LegendCodeCheck.check(found, unknown, existing, Set.of());
    }

    @Test
    void unknownCodeInTheLegendBecomesASuggestion() {
        Result r = check(List.of(work("Q1", "06:30", "14:00")), Set.of("Q1"), Set.of("ZZ"));

        assertThat(r.warnings()).isEmpty();
        Suggestion s = r.suggestions().getFirst();
        assertThat(s.code()).isEqualTo("Q1");
        assertThat(s.name()).isEqualTo("Testdienst Q1");
        assertThat(s.start()).isEqualTo(LocalTime.of(6, 30));
        assertThat(s.end()).isEqualTo(LocalTime.of(14, 0));
        assertThat(s.hours()).isEqualTo("7.50"); // only the decimal sign changes, never recalculated
        assertThat(s.category()).isEqualTo(ShiftCategory.FRUEH);
        assertThat(s.blocksDay()).isFalse();
        assertThat(s.night()).isFalse();
        assertThat(s.legendText()).isEqualTo("Q1 Testdienst 06:30-14:00");
    }

    @Test
    void existingCodeIsNeverSuggestedInAnyCase() {
        Result r = check(List.of(work("zz", "06:00", "12:00")), Set.of("zz"), Set.of("ZZ"));

        assertThat(r.suggestions()).isEmpty();
    }

    @Test
    void codesNotUsedInThePlanOrRejectedAreLeftOut() {
        List<LegendCode> found = List.of(work("Q1", "06:00", "12:00"), work("Q2", "13:00", "20:00"));

        assertThat(check(found, Set.of("Q1"), Set.of()).suggestions()).extracting(Suggestion::code)
                .containsExactly("Q1");
        assertThat(LegendCodeCheck.check(found, Set.of("Q1", "Q2"), Set.of(), Set.of("q2")).suggestions())
                .extracting(Suggestion::code).containsExactly("Q1");
    }

    @Test
    void noLegendNoSuggestion() {
        assertThat(check(null, Set.of("Q1"), Set.of()).suggestions()).isEmpty();
        assertThat(check(List.of(), Set.of("Q1"), Set.of()).suggestions()).isEmpty();
    }

    @Test
    void endBeforeStartIsANightShift() {
        Suggestion s = check(List.of(work("Q9", "21:00", "06:30")), Set.of("Q9"), Set.of()).suggestions().getFirst();

        assertThat(s.night()).isTrue();
        assertThat(s.category()).isEqualTo(ShiftCategory.NACHT);
    }

    @Test
    void workFromNoonIsLateAndWithoutTimesThePdlChooses() {
        assertThat(check(List.of(work("Q5", "12:00", "20:00")), Set.of("Q5"), Set.of()).suggestions().getFirst()
                .category()).isEqualTo(ShiftCategory.SPAET);
        LegendCode noTimes = new LegendCode("Q6", "Testdienst", null, null, "WORK", null, false, "Q6 Testdienst");
        Suggestion s = check(List.of(noTimes), Set.of("Q6"), Set.of()).suggestions().getFirst();
        assertThat(s.category()).isNull();
        assertThat(s.start()).isNull();
        assertThat(s.hours()).isNull();
    }

    @Test
    void absenceAndFreeBlockTheDay() {
        LegendCode away = new LegendCode("QA", "Testabwesend", null, null, "ABSENCE", null, false, "QA Testabwesend");
        LegendCode free = new LegendCode("QF", "Testfrei", null, null, "free", null, false, "QF Testfrei");

        List<Suggestion> s = check(List.of(away, free), Set.of("QA", "QF"), Set.of()).suggestions();

        assertThat(s).extracting(Suggestion::category).containsExactly(ShiftCategory.ABWESEND, ShiftCategory.MARKER);
        assertThat(s).allMatch(Suggestion::blocksDay);
    }

    @Test
    void holidayBlocksTheDayAndKeepsNoHours() {
        // Urlaub counts in days, not hours (user 2026-12-17): legend hours are dropped
        LegendCode holiday = new LegendCode("QU", "Testurlaub", null, null, "HOLIDAY", "8,00", false, "QU Testurlaub 8,00");

        Suggestion s = check(List.of(holiday), Set.of("QU"), Set.of()).suggestions().getFirst();

        assertThat(s.category()).isEqualTo(ShiftCategory.ABWESEND);
        assertThat(s.blocksDay()).isTrue();
        assertThat(s.hours()).isNull();
    }

    @Test
    void aMarkIsAMarkerThatDoesNotBlockTheDay() {
        LegendCode station = new LegendCode("QS", "Teststation", null, null, "mark", null, false, "QS Teststation");
        LegendCode meeting = new LegendCode("QM", "Testbesprechung", null, null, "MARK", "1,5", false, "QM Testbesprechung 1,5");

        List<Suggestion> s = check(List.of(station, meeting), Set.of("QS", "QM"), Set.of()).suggestions();

        assertThat(s).extracting(Suggestion::category).containsOnly(ShiftCategory.MARKER);
        assertThat(s).noneMatch(Suggestion::blocksDay);
        assertThat(s).extracting(Suggestion::hours).containsExactly(null, "1.5");
    }

    @Test
    void badSuggestionsAreDroppedWithAWarning() {
        List<LegendCode> found = List.of(
                work("Q1", "6:30", "14:00"),                                                   // not HH:mm
                work("Q2", "06:30", "25:00"),                                                  // no time
                work("Q3", "06:30", null),                                                     // half a range
                new LegendCode("Q4", " ", null, null, "WORK", null, false, "Q4"),              // no name
                new LegendCode("Q5", "Test", null, null, "WORK", null, false, " "),            // no legend line
                new LegendCode("Q6", "Test", null, null, "SICK", null, false, "Q6 Test"),      // unknown kind
                new LegendCode("Q7", "Test", "06:00", "10:00", "WORK", null, true, "Q7 Test"), // split shift
                new LegendCode("Q8 X", "Test", null, null, "WORK", null, false, "Q8 X Test"),  // space
                new LegendCode("Q".repeat(21), "Test", null, null, "WORK", null, false, "Q")); // too long
        Set<String> unknown = Set.of("Q1", "Q2", "Q3", "Q4", "Q5", "Q6", "Q7", "Q8 X", "Q".repeat(21));

        Result r = check(found, unknown, Set.of());

        assertThat(r.suggestions()).isEmpty();
        assertThat(r.warnings()).hasSize(9).allMatch(w -> w.startsWith("KI-Vorschlag für Dienstcode"));
    }

    @Test
    void theLegendLineMustNameTheCode() {
        // invented legend lines: the AI gave FW the line of WF
        LegendCode fw = new LegendCode("FW", "Wunsch Frei", null, null, "FREE", null, false, "WF Wunsch Frei 12:00-12:00");
        LegendCode wStar = new LegendCode("W*", "Wunschfrei", null, null, "FREE", "0,0", false, "W* Wunschfrei – 0,0");
        LegendCode kal = new LegendCode("KaL", "Krank", null, null, "ABSENCE", null, false, "Kal Krank");

        Result r = check(List.of(fw, wStar, kal), Set.of("FW", "W*", "KaL"), Set.of());

        assertThat(r.suggestions()).extracting(Suggestion::code).containsExactly("W*", "KaL");
        assertThat(r.warnings()).singleElement().asString().contains("FW").contains("nicht in der Legendenzeile");
        assertThat(LegendCodeCheck.inLine("F", "FLa FrühLang")).isFalse();
        assertThat(LegendCodeCheck.inLine("F6", "„F6 Frühdienst (7,00h)“")).isTrue();
    }

    @Test
    void aCodeTwiceInTheAnswerIsNoSuggestion() {
        Result r = check(List.of(work("Q1", "06:00", "12:00"), work("q1", "07:00", "13:00")), Set.of("Q1"), Set.of());

        assertThat(r.suggestions()).isEmpty();
        assertThat(r.warnings()).singleElement().asString().contains("mehrmals");
    }

    @Test
    void hoursOnlyAsWritten() {
        assertThat(LegendCodeCheck.hours("7,75")).isEqualTo("7.75");
        assertThat(LegendCodeCheck.hours("8")).isEqualTo("8");
        assertThat(LegendCodeCheck.hours("7 Std.")).isEqualTo("7");
        assertThat(LegendCodeCheck.hours("(8,00h)")).isEqualTo("8.00");
        assertThat(LegendCodeCheck.hours("5,92h")).isEqualTo("5.92");
        assertThat(LegendCodeCheck.hours("ca. 7")).isNull();
        assertThat(LegendCodeCheck.hours("7,5 + 1")).isNull();
        assertThat(LegendCodeCheck.hours(null)).isNull();
    }
}
