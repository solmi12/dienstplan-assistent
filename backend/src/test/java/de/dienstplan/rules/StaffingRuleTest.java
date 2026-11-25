package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.*;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Staffing numbers here are TEST VALUES, not the home's real numbers (the PDL sets those).
 * 2026-12-17 is a Thursday.
 */
class StaffingRuleTest {

    private final StaffingRule rule = new StaffingRule();

    private final Employee fk1 = employee("Fachkraft Eins", FACHKRAFT, AB);
    private final Employee fk2 = employee("Fachkraft Zwei", FACHKRAFT, AB);
    private final Employee fk3 = employee("Fachkraft Drei", FACHKRAFT, AB);
    private final Employee h1 = employee("Helfer Eins", HELFER, AB);
    private final Employee h2 = employee("Helfer Zwei", HELFER, AB);
    private final Employee h3 = employee("Helfer Drei", HELFER, AB);
    private final Employee azubi = employee("Azubi Eins", AZUBI, AB);
    private final Employee verwaltung = employee("Verwaltung Eins", VERWALTUNG, AB);
    private final Employee nbHelfer = employee("Helfer Neubau", HELFER, NB);

    /** Früh Altbau: at least 1 Fachkraft and 2 Helfer. */
    private final Requirement fruehAb = new Requirement(AB.id(), Category.FRUEH, 1, 2);

    private List<Violation> check(TestPlan plan, Requirement... reqs) {
        return check(plan, RuleSettings.defaults().withRequirements(List.of(reqs)));
    }

    private List<Violation> check(TestPlan plan, RuleSettings settings) {
        return rule.check(plan.build(), settings);
    }

    private static TestPlan thursday() {
        return plan("2026-12-17", "2026-12-17");
    }

    // ---- minimum ----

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
    void emptyShiftReportsFachkraftAndHelfer() {
        assertThat(check(thursday(), fruehAb)).extracting(Violation::message).containsExactly(
                "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1",
                "Do 17.12., Früh Altbau: 0 Helfer, mindestens 2");
    }

    @Test
    void sameNumbersEveryDay() {
        assertThat(check(plan("2026-12-14", "2026-12-20"), fruehAb)).extracting(Violation::date).hasSize(14)
                .contains(LocalDate.parse("2026-12-19"), LocalDate.parse("2026-12-20")); // weekend too
    }

    @Test
    void missingFachkraftIsReportedEvenWhenHelferAreEnough() {
        assertThat(check(thursday().assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6)
                .assign(h3, "2026-12-17", F6), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_FACHKRAFT");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-17"));
                    assertThat(v.buildingId()).isEqualTo(AB.id());
                    assertThat(v.employeeId()).isNull();
                });
    }

    @Test
    void extraFachkraftFillsAHelferPlace() {
        // 2 Fachkräfte + 1 Helfer: one Fachkraft is needed as Fachkraft, the other fills a Helfer place
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", F6)
                .assign(h1, "2026-12-17", F6), fruehAb)).isEmpty();
    }

    @Test
    void tooFewHelfer() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_STAFF");
                    assertThat(v.strength()).isEqualTo(Strength.HARD);
                    assertThat(v.message()).isEqualTo("Do 17.12., Früh Altbau: 1 Helfer, mindestens 2");
                });
    }

    @Test
    void otherCategoriesDoNotCount() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", S).assign(h1, "2026-12-17", SLA)
                .assign(h2, "2026-12-17", GD), fruehAb)).extracting(Violation::rule)
                .containsExactly("MIN_FACHKRAFT", "MIN_STAFF");
    }

    @Test
    void administrationCodesDoNotCountEvenForAFachkraft() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", A1).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F6), fruehAb)).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1");
    }

    @Test
    void missingFachkraftNamesFachkraefteInVerwaltungAsHint() {
        Employee fkNb = employee("Fachkraft Neubau", FACHKRAFT, NB, AB);
        assertThat(check(thursday().assign(fk1, "2026-12-17", A1).assign(fkNb, "2026-12-17", A3)
                .assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_FACHKRAFT");
                    assertThat(v.hint()).isEqualTo("Fachkraft in Verwaltung heute: Fachkraft Eins (A1), "
                            + "Fachkraft Neubau (A3). Als Fachkraft für diesen Dienst einsetzen?");
                });
    }

    @Test
    void hintOnlyNamesFachkraefteWhoMayWorkOnThatStation() {
        Employee fkOnlyNb = employee("Fachkraft Nur Neubau", FACHKRAFT, NB);
        assertThat(check(thursday().assign(fkOnlyNb, "2026-12-17", A1), fruehAb))
                .filteredOn(v -> v.rule().equals("MIN_FACHKRAFT"))
                .singleElement().satisfies(v -> assertThat(v.hint()).isNull());
    }

    @Test
    void helferGapHasNoHint() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", A1), fruehAb))
                .singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("MIN_STAFF");
                    assertThat(v.hint()).isNull();
                });
    }

    @Test
    void otherStationDoesNotCount() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(nbHelfer, "2026-12-17", F6), fruehAb)).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 1 Helfer, mindestens 2");
    }

    @Test
    void personWorkingOnAnotherStationCountsThere() {
        Employee nbFachkraft = employee("Fachkraft Neubau", FACHKRAFT, NB, AB);
        assertThat(check(thursday().at(nbFachkraft, "2026-12-17", F6, AB.id()).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F6), fruehAb)).isEmpty();
    }

    @Test
    void requirementWithoutStationCountsAllStations() {
        Requirement night = new Requirement(null, Category.NACHT, 1, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", NFK).assign(nbHelfer, "2026-12-17", N), night)).isEmpty();
        assertThat(check(thursday().assign(h1, "2026-12-17", N), night)).extracting(Violation::message)
                .containsExactly("Do 17.12., Nacht alle Stationen: keine Fachkraft, mindestens 1");
    }

    @Test
    void nightCountsOnTheDayItStarts() {
        Requirement night = new Requirement(AB.id(), Category.NACHT, 1, 0);
        assertThat(check(plan("2026-12-17", "2026-12-18").assign(fk1, "2026-12-17", NFK), night))
                .extracting(Violation::date).containsExactly(LocalDate.parse("2026-12-18"));
    }

    @Test
    void personWithTwoEntriesCountsOnce() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(h1, "2026-12-17", F1), fruehAb)).extracting(Violation::message)
                .containsExactly("Do 17.12., Früh Altbau: 1 Helfer, mindestens 2");
    }

    // ---- who counts as what ----

    @Test
    void fachkraftOnAHelferCodeCountsAsHelfer() {
        ShiftCode nHelfer = allowing(N, HELFER, AZUBI);
        ShiftCode nfk = allowing(NFK, FACHKRAFT);
        Requirement night = new Requirement(AB.id(), Category.NACHT, 1, 1);
        assertThat(check(thursday().assign(fk1, "2026-12-17", nHelfer).assign(h1, "2026-12-17", nHelfer), night))
                .extracting(Violation::message)
                .containsExactly("Do 17.12., Nacht Altbau: keine Fachkraft, mindestens 1");
        assertThat(check(thursday().assign(fk1, "2026-12-17", nfk).assign(h1, "2026-12-17", nHelfer), night)).isEmpty();
    }

    @Test
    void whileWhoMayWorkItIsNotSetTheGroupDecides() {
        Requirement night = new Requirement(AB.id(), Category.NACHT, 1, 0);
        assertThat(check(thursday().assign(fk1, "2026-12-17", N), night)).isEmpty();
    }

    @Test
    void fachkraftWithHelferAndFachkraftEntryCountsAsFachkraft() {
        Requirement night = new Requirement(AB.id(), Category.NACHT, 1, 0);
        assertThat(check(thursday().assign(fk1, "2026-12-17", allowing(N, HELFER))
                .assign(fk1, "2026-12-17", allowing(NFK, FACHKRAFT)), night)).isEmpty();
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
                .assign(h2, "2026-12-17", F6), fruehAb)).extracting(Violation::rule).containsExactly("MIN_FACHKRAFT");
    }

    @Test
    void verwaltungSonstigeAndMissingGroupNeverCount() {
        Employee sonstige = employee("Sonstige Eins", SONSTIGE, AB);
        Employee noGroup = employee("Gruppe fehlt", null, AB);
        assertThat(check(thursday().assign(verwaltung, "2026-12-17", F6).assign(sonstige, "2026-12-17", F6)
                .assign(noGroup, "2026-12-17", F6), fruehAb)).extracting(Violation::message).containsExactly(
                "Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1",
                "Do 17.12., Früh Altbau: 0 Helfer, mindestens 2");
    }

    @Test
    void severalFachkraefteMissingUsesPlural() {
        Requirement req = new Requirement(AB.id(), Category.FRUEH, 3, 0);
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", F6), req))
                .extracting(Violation::message).containsExactly("Do 17.12., Früh Altbau: 2 Fachkräfte, mindestens 3");
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6), req))
                .extracting(Violation::message).containsExactly("Do 17.12., Früh Altbau: 1 Fachkraft, mindestens 3");
    }

    // ---- "better" (ideal) ----

    /** Früh Altbau: minimum 1 Fachkraft + 2 Helfer, better 2 Fachkräfte + 3 Helfer. */
    private final Requirement fruehAbIdeal = new Requirement(AB.id(), Category.FRUEH, 1, 2, 2, 3);

    @Test
    void minimumKeptButBelowBetterIsASoftNote() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6)
                .assign(h2, "2026-12-17", F6), fruehAbIdeal)).singleElement().satisfies(v -> {
                    assertThat(v.rule()).isEqualTo("IDEAL_STAFF");
                    assertThat(v.strength()).isEqualTo(Strength.SOFT);
                    assertThat(v.message()).isEqualTo(
                            "Do 17.12., Früh Altbau: 1 Fachkraft und 2 Helfer, besser 2 Fachkräfte und 3 Helfer");
                });
    }

    @Test
    void betterNumbersReachedGivesNothing() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", F6)
                .assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6).assign(h3, "2026-12-17", F6),
                fruehAbIdeal)).isEmpty();
    }

    @Test
    void extraFachkraftFillsABetterHelferPlace() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(fk2, "2026-12-17", F6)
                .assign(fk3, "2026-12-17", F6).assign(h1, "2026-12-17", F6).assign(h2, "2026-12-17", F6),
                fruehAbIdeal)).isEmpty();
    }

    @Test
    void belowMinimumGivesOnlyTheHardViolation() {
        assertThat(check(thursday().assign(fk1, "2026-12-17", F6).assign(h1, "2026-12-17", F6), fruehAbIdeal))
                .extracting(Violation::rule).containsExactly("MIN_STAFF");
    }

    @Test
    void betterOnlyForHelfer() {
        Requirement req = new Requirement(AB.id(), Category.SPAET, 1, 2, null, 3);
        assertThat(check(thursday().assign(fk1, "2026-12-17", S).assign(h1, "2026-12-17", S)
                .assign(h2, "2026-12-17", S), req)).extracting(Violation::message)
                .containsExactly("Do 17.12., Spät Altbau: 1 Fachkraft und 2 Helfer, besser 1 Fachkraft und 3 Helfer");
    }

    @Test
    void invalidRequirementsAreRejected() {
        assertThatThrownBy(() -> new Requirement(AB.id(), Category.VERWALTUNG, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Requirement(AB.id(), Category.FRUEH, -1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Requirement(AB.id(), Category.FRUEH, 2, 2, 1, 3))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
