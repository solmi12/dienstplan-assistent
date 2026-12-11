package de.dienstplan.rules;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The counter row's status, same counting as StaffingRule (extra Fachkräfte fill Helfer places). */
class StaffingLevelTest {

    static final Requirement MIN_1_1 = new Requirement(null, Category.FRUEH, 1, 1, null, null);
    static final Requirement BETTER_2_2 = new Requirement(null, Category.FRUEH, 1, 1, 2, 2);

    @Test
    void belowTheFachkraftMinimum() {
        assertThat(StaffingLevel.of(new StaffCount(0, 3), MIN_1_1).status()).isEqualTo(StaffingLevel.Status.BELOW_MIN);
    }

    @Test
    void anExtraFachkraftFillsAHelferPlace() {
        StaffingLevel level = StaffingLevel.of(new StaffCount(2, 0), MIN_1_1);
        assertThat(level.helferPlaces()).isEqualTo(1);
        assertThat(level.status()).isEqualTo(StaffingLevel.Status.OK);
    }

    @Test
    void minimumWithoutBetterIsOk() {
        assertThat(StaffingLevel.of(new StaffCount(1, 1), MIN_1_1).status()).isEqualTo(StaffingLevel.Status.OK);
    }

    @Test
    void minimumReachedButNotBetter() {
        assertThat(StaffingLevel.of(new StaffCount(1, 1), BETTER_2_2).status()).isEqualTo(StaffingLevel.Status.BELOW_IDEAL);
        assertThat(StaffingLevel.of(new StaffCount(2, 2), BETTER_2_2).status()).isEqualTo(StaffingLevel.Status.OK);
        // a third Fachkraft fills the second "better" Helfer place
        assertThat(StaffingLevel.of(new StaffCount(3, 1), BETTER_2_2).status()).isEqualTo(StaffingLevel.Status.OK);
    }

    @Test
    void belowMinimumWinsOverBetter() {
        assertThat(StaffingLevel.of(new StaffCount(0, 0), BETTER_2_2).status()).isEqualTo(StaffingLevel.Status.BELOW_MIN);
    }
}
