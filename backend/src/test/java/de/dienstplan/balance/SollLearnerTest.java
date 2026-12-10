package de.dienstplan.balance;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.dienstplan.balance.SollFormula.Period;
import de.dienstplan.balance.SollLearner.Observation;

/** Contract hours and Soll values are TEST VALUES, made with the formula under test (no real data). */
class SollLearnerTest {

    static final YearMonth MARCH_2027 = YearMonth.of(2027, 3); // 23 days Mo–Fr, 27 days Mo–Sa, 31 days

    @Test
    void formulasOnAKnownMonth() {
        BigDecimal h = new BigDecimal("38.50");
        assertThat(SollFormula.weekdays(MARCH_2027)).isEqualTo(23);
        assertThat(SollFormula.monToSat(MARCH_2027)).isEqualTo(27);
        assertThat(SollFormula.WEEKDAYS.soll(h, MARCH_2027)).isEqualByComparingTo("177.10");     // 38,5 / 5 × 23
        assertThat(SollFormula.MON_TO_SAT.soll(h, MARCH_2027)).isEqualByComparingTo("173.25");   // 38,5 / 6 × 27
        assertThat(SollFormula.CALENDAR_DAYS.soll(h, MARCH_2027)).isEqualByComparingTo("170.50"); // 38,5 / 7 × 31
        assertThat(SollFormula.AVERAGE_WEEKS.soll(h, MARCH_2027)).isEqualByComparingTo("166.83"); // 38,5 × 13 / 3
        assertThat(SollFormula.FOUR_WEEKS.soll(h, MARCH_2027)).isEqualByComparingTo("154.00");
        assertThat(SollFormula.YEAR_TWELFTH.soll(new BigDecimal("104"), MARCH_2027)).isEqualByComparingTo("8.67");
        assertThat(SollFormula.YEAR_FOUR_WEEKS.soll(new BigDecimal("104"), MARCH_2027)).isEqualByComparingTo("8.00");
    }

    @Test
    void theFormulaThatGivesTheReadSollIsRecommended() {
        List<Observation> seen = new ArrayList<>();
        for (int m = 1; m <= 6; m++) {
            YearMonth month = YearMonth.of(2027, m);
            seen.add(obs("Test, Anna", month, "38.50", SollFormula.WEEKDAYS.soll(new BigDecimal("38.50"), month)));
            seen.add(obs("Test, Berta", month, "20.00", SollFormula.WEEKDAYS.soll(new BigDecimal("20.00"), month)));
        }
        // one month that does not fit (e.g. a holiday the app does not know)
        seen.set(0, obs("Test, Anna", YearMonth.of(2027, 1), "38.50", new BigDecimal("154.00")));

        SollLearner.Result week = SollLearner.learn(Period.WOCHE, seen);

        assertThat(week.observations()).isEqualTo(12);
        assertThat(week.recommended()).isEqualTo(SollFormula.WEEKDAYS);
        assertThat(week.candidates().get(0)).isEqualTo(new SollLearner.Candidate(SollFormula.WEEKDAYS, 11, 12));
        assertThat(week.candidates()).extracting(SollLearner.Candidate::formula).doesNotContain(SollFormula.YEAR_TWELFTH);
        assertThat(week.mismatches()).singleElement().satisfies(m -> {
            assertThat(m.name()).isEqualTo("Test, Anna");
            assertThat(m.soll()).isEqualByComparingTo("154.00");
            assertThat(m.computed()).isEqualByComparingTo(SollFormula.WEEKDAYS.soll(new BigDecimal("38.50"), YearMonth.of(2027, 1)));
        });
    }

    @Test
    void yearlyContractsAreLearnedApartAndNothingMatchingMeansNoRecommendation() {
        List<Observation> seen = List.of(
                obsYear("Test, Mini", YearMonth.of(2027, 2), "104.00", "8.00"),
                obsYear("Test, Mini", YearMonth.of(2027, 3), "104.00", "8.00"),
                obs("Test, Anna", YearMonth.of(2027, 3), "38.50", "123.45"));

        SollLearner.Result year = SollLearner.learn(Period.JAHR, seen);
        assertThat(year.recommended()).isEqualTo(SollFormula.YEAR_FOUR_WEEKS);
        assertThat(year.mismatches()).isEmpty();

        SollLearner.Result week = SollLearner.learn(Period.WOCHE, seen);
        assertThat(week.observations()).isEqualTo(1);
        assertThat(week.recommended()).isNull();
        assertThat(week.mismatches()).isEmpty();

        assertThat(SollLearner.learn(Period.WOCHE, List.of()).recommended()).isNull();
    }

    private static Observation obs(String name, YearMonth month, String hours, BigDecimal soll) {
        return new Observation(name, month, hours + " Std./Woche", new BigDecimal(hours), Period.WOCHE, soll);
    }

    private static Observation obs(String name, YearMonth month, String hours, String soll) {
        return obs(name, month, hours, new BigDecimal(soll));
    }

    private static Observation obsYear(String name, YearMonth month, String hours, String soll) {
        return new Observation(name, month, hours + " Std./Jahr", new BigDecimal(hours), Period.JAHR, new BigDecimal(soll));
    }
}
