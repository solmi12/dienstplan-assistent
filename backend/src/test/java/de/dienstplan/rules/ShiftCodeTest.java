package de.dienstplan.rules;

import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class ShiftCodeTest {

    private static final LocalDate WED = LocalDate.parse("2026-12-02");

    @Test
    void dayShiftEndsTheSameDay() {
        assertThat(S.startOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-02T13:35"));
        assertThat(S.endOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-02T20:45"));
    }

    @Test
    void nightEndsTheNextMorning() {
        assertThat(N.startOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-02T20:00"));
        assertThat(N.endOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-03T06:45"));
    }

    @Test
    void splitShiftRunsFromFirstStartToLastEnd() {
        assertThat(GD.times()).hasSize(2);
        assertThat(GD.startOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-02T06:45"));
        assertThat(GD.endOn(WED)).isEqualTo(LocalDateTime.parse("2026-12-02T20:45"));
    }

    @Test
    void onlyCodesWithPaidHoursAreWorkingTime() {
        assertThat(F6.isWorkingTime()).isTrue();
        assertThat(GD.isWorkingTime()).isTrue();
        assertThat(A3.isWorkingTime()).isTrue();
        assertThat(UR.isWorkingTime()).as("08:00-08:00, no hours").isFalse();
        assertThat(X.isWorkingTime()).as("12:00-12:00, no hours").isFalse();
    }

    @Test
    void hoursAreKeptAsWritten() {
        assertThat(S.hours()).hasToString("6.67");
        assertThat(F6.hours()).hasToString("7.00");
        assertThat(UR.hours()).isNull();
    }

    @Test
    void allowedQualificationsCanBeNotSetYet() {
        assertThat(F6.allowed()).isNull();
    }
}
