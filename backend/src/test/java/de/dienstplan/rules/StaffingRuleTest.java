package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.*;
import static de.dienstplan.rules.TestPlan.*;
import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.THURSDAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Staffing numbers here are TEST VALUES, not the home's real numbers (the PDL sets those).
 * 2026-12-17 is a Thursday, 2026-12-18 a Friday.
 */
class StaffingRuleTest {

    private final StaffingRule rule = new StaffingRule();

    private final Employee fk1 = employee("Fachkraft Eins", FACHKRAFT, AB);
    private final Employee fk2 = employee("Fachkraft Zwei", FACHKRAFT, AB);
    private final Employee h1 = employee("Helfer Eins", HELFER, AB);
    private final Employee h2 = employee("Helfer Zwei", HELFER, AB);
    private final Employee azubi = employee("Azubi Eins", AZUBI, AB);
    private final Employee verwaltung = employee("Verwaltung Eins", VERWALTUNG, AB);
    private final Employee nbHelfer = employee("Helfer Neubau", HELFER, NB);

    /** Thursday Früh in Altbau: 3 people, 1 Fachkraft. */
    private final Requirement fruehAb = new Requirement(AB.id(), THURSDAY, Category.FRUEH, 3, 1);

    private List<Violation> check(TestPlan plan, Requirement... reqs) {
        return check(plan, RuleSettings.defaults().withRequirements(List.of(reqs)));
    }

    private List<Violation> check(TestPlan plan, RuleSettings settings) {
        return rule.check(plan.build(), settings);
    }

    private static TestPlan thursday() {
        return plan("2026-12-17", "2026-12-17");
    }

    @Test
    void fullShiftHasNoViolation() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F1), fruehAb)).isEmpty();
    }

    @Test
    void noRequirementsMeansNoStaffingCheck() {
        assertThat(check(thursday(), RuleSettings.defaults())).isEmpty();
    }

    @Test
    void emptyShiftReportsStaffAndFachkraft() {
        assertThat(check(thursday(), fruehAb)).extracting(Violation::message).containsExactly(
                "Do 17.12., Früh Altbau: 0 Personen, mindestens 3",
                "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1");
    }

    @Test
    void missingFachkraftIsReportedEvenWhenTotalIsReached() {
        assertThat(check(thursday().assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6)
                .assign(azubi, "2026-12-17", F6), new Requirement(AB.id(), THURSDAY, Category.FRUEH, 2, 1)))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_FACHKRAFT");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-17"));
                    assertThat(v.buildingId()).isEqualTo(AB.id());
                    assertThat(v.employeeId()).isNull();
                });
    }

    @Test
    void onlyTheRequirementsWeekdayIsChecked() {
        // Thursday requirement, plan only has Friday
        assertThat(check(plan("2026-12-18", "2026-12-18"), fruehAb)).isEmpty();
        // a whole week: only Thursday is checked
        assertThat(check(plan("2026-12-14", "2026-12-20"), fruehAb)).extracting(Violation::date)
                .containsOnly(LocalDate.parse("2026-12-17"));
    }

    @Test
    void otherCategoriesDoNotCount() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", S).assign(h1, "2026-12-17", SLA)
                .assign(h2, "2026-12-17", GD), fruehAb)).extracting(Violation::rule)
                .containsExactly("MIN_STAFF", "MIN_FACHKRAFT");
    }

    @Test
    void administrationCodesDoNotCountEvenForAFachkraft() {
        // A1 is Verwaltung and not care, even though it is an early shift
        assertThat(check(thursday().assign(fk1, "2026-12-17", A1).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F6), fruehAb)).extracting(Violation::message).containsExactly(
                "Do 17.12., Früh Altbau: 2 Personen, mindestens 3",
                "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1");
    }

    @Test
    void missingFachkraftNamesFachkraefteInVerwaltungAsHint() {
        Employee fkNb = employee("Fachkraft Neubau", FACHKRAFT, NB, AB);
        assertThat(check(thursday().assign(fk1, "2026-12-17", A1).assign(fkNb, "2026-12-17", A3)
                .assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6).assign(azubi, "2026-12-17", F6), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_FACHKRAFT");
                    assertThat(v.hint()).isEqualTo("Fachkraft in Verwaltung heute: Fachkraft Eins (A1), "
                            + "Fachkraft Neubau (A3). Als Fachkraft für diesen Dienst einsetzen?");
                });
    }

    @Test
    void hintOnlyNamesFachkraefteWhoMayWorkInThatBuilding() {
        Employee fkOnlyNb = employee("Fachkraft Nur Neubau", FACHKRAFT, NB);
        assertThat(check(thursday().assign(fkOnlyNb, "2026-12-17", A1).assign(verwaltung, "2026-12-17", A1), fruehAb))
                .filteredOn(v -> v.rule().equals("MIN_FACHKRAFT"))
                .singleElement().satisfies(v -> assertThat(v.hint()).isNull());
    }

    @Test
    void staffGapHasNoHint() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", A1), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_STAFF");
                    assertThat(v.hint()).isNull();
                });
    }

    @Test
    void otherBuildingDoesNotCount() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(nbHelfer, "2026-12-17", F6), fruehAb)).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 2 Personen, mindestens 3");
    }

    @Test
    void personWorkingInAnotherBuildingCountsThere() {
        Employee nbFachkraft = employee("Fachkraft Neubau", FACHKRAFT, NB, AB);
        assertThat(check(thursday().at(nbFachkraft, "2026-12-17", F6, AB.id()).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F6), fruehAb)).isEmpty();
    }

    @Test
    void requirementWithoutBuildingCountsAllBuildings() {
        // one night rule for both houses: 2 people, 1 Fachkraft
        Requirement night = new Requirement(null, THURSDAY, Category.NACHT, 2, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", NFK).assign(nbHelfer, "2026-12-17", N), night))
                .isEmpty();
        assertThat(check(thursday().assign(h1, "2026-12-17", N), night)).extracting(Violation::message)
                .containsExactly("Do 17.12., Nacht alle Häuser: 1 Person, mindestens 2",
                        "Do 17.12., Nacht alle Häuser: keine Fachkraft, mindestens 1");
    }

    @Test
    void nightCountsOnTheDayItStarts() {
        Requirement fridayNight = new Requirement(AB.id(), FRIDAY, Category.NACHT, 1, 1);
        // night starting Thursday does not cover Friday's night
        assertThat(check(plan("2026-12-17", "2026-12-18").assign(fk1, "2026-12-17", NFK), fridayNight))
                .extracting(Violation::rule).containsExactly("MIN_STAFF", "MIN_FACHKRAFT");
        assertThat(check(plan("2026-12-17", "2026-12-18").assign(fk1, "2026-12-18", NFK), fridayNight)).isEmpty();
    }

    @Test
    void fachkraftOnAHelferCodeCountsAsHelfer() {
        // test settings: the PDL opened N for Helfer only, NFK for Fachkräfte
        ShiftCode nHelfer = allowing(N, HELFER, AZUBI);
        ShiftCode nfk = allowing(NFK, FACHKRAFT);
        Requirement night = new Requirement(AB.id(), THURSDAY, Category.NACHT, 2, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", nHelfer).assign(h1, "2026-12-17", nHelfer), night))
                .extracting(Violation::message)
                .containsExactly("Do 17.12., Nacht Altbau: keine Fachkraft, mindestens 1");
        assertThat(check(thursday().assign(fk1, "2026-12-17", nfk).assign(h1, "2026-12-17", nHelfer), night))
                .isEmpty();
    }

    @Test
    void fachkraftOnAMixedCodeCountsAsFachkraft() {
        ShiftCode f6 = allowing(F6, FACHKRAFT, HELFER, AZUBI);
        assertThat(check(thursday().assign(fk1, "2026-12-17", f6).assign(h1, "2026-12-17", f6)
                .assign(h2, "2026-12-17", f6), fruehAb)).isEmpty();
    }

    @Test
    void whileWhoMayWorkItIsNotSetTheGroupDecides() {
        // N without allowed groups (as loaded from the legend): Fachkraft counts as Fachkraft
        Requirement night = new Requirement(AB.id(), THURSDAY, Category.NACHT, 1, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", N), night)).isEmpty();
    }

    @Test
    void fachkraftWithHelferAndFachkraftEntryCountsAsFachkraft() {
        Requirement night = new Requirement(AB.id(), THURSDAY, Category.NACHT, 1, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", allowing(N, HELFER))
                .assign(fk1, "2026-12-17", allowing(NFK, FACHKRAFT)), night)).isEmpty();
    }

    @Test
    void personWithTwoEntriesCountsOnce() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk1, "2026-12-17", F1)
                .assign(h1, "2026-12-17", F6), fruehAb)).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 2 Personen, mindestens 3");
    }

    @Test
    void azubiCountsAsHelferUnlessThePdlTurnsItOff() {
        TestPlan plan = thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(azubi, "2026-12-17", F6);
        RuleSettings settings = RuleSettings.defaults().withRequirements(List.of(fruehAb));
        assertThat(check(plan, settings)).isEmpty();
        assertThat(check(plan, settings.withAzubiCountsAsHelfer(false))).extracting(Violation::rule)
                .containsExactly("MIN_STAFF");
    }

    @Test
    void azubiNeverCountsAsFachkraft() {
        assertThat(check(thursday().assign(azubi, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                        .assign(h2, "2026-12-17", F6),
                RuleSettings.defaults().withRequirements(List.of(fruehAb))))
                .extracting(Violation::rule).containsExactly("MIN_FACHKRAFT");
    }

    @Test
    void verwaltungSonstigeAndMissingGroupNeverCount() {
        Employee sonstige = employee("Sonstige Eins", SONSTIGE, AB);
        Employee noGroup = employee("Gruppe fehlt", null, AB);
        assertThat(check(thursday().assign(verwaltung, "2026-12-17", F6).assign(sonstige, "2026-12-17", F6)
                .assign(noGroup, "2026-12-17", F6), fruehAb)).extracting(Violation::message).containsExactly(
                "Do 17.12., Früh Altbau: 0 Personen, mindestens 3",
                "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1");
    }

    @Test
    void severalFachkraefteMissingUsesPlural() {
        Requirement req = new Requirement(AB.id(), THURSDAY, Category.FRUEH, 2, 2);
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6), req))
                .extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 1 Fachkraft, mindestens 2");
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", F6),
                new Requirement(AB.id(), THURSDAY, Category.FRUEH, 3, 3))).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 2 Personen, mindestens 3",
                        "Do 17.12., Früh Altbau: 2 Fachkräfte, mindestens 3");
    }

    @Test
    void invalidRequirementsAreRejected() {
        assertThatThrownBy(() -> new Requirement(AB.id(), THURSDAY, Category.FRUEH, 1, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Requirement(AB.id(), THURSDAY, Category.VERWALTUNG, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Requirement(AB.id(), THURSDAY, Category.FRUEH, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
