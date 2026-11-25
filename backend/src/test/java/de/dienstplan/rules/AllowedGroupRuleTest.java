package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.*;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

/** "Who may work it" values here are TEST SETTINGS (the PDL sets the real ones). 2026-12-17 is a Thursday. */
class AllowedGroupRuleTest {

    private final AllowedGroupRule rule = new AllowedGroupRule();

    private final Employee fk = employee("Fachkraft Eins", FACHKRAFT, AB);
    private final Employee helfer = employee("Helfer Eins", HELFER, AB);
    private final Employee azubi = employee("Azubi Eins", AZUBI, AB);
    private final Employee verwaltung = employee("Verwaltung Eins", VERWALTUNG, AB);
    private final Employee noGroup = employee("Ohne Gruppe", null, AB);

    private final ShiftCode nfk = allowing(NFK, FACHKRAFT);
    private final ShiftCode nHelfer = allowing(N, HELFER);
    private final ShiftCode a1 = allowing(A1, FACHKRAFT, VERWALTUNG);

    private List<Violation> check(Employee e, ShiftCode code) {
        return rule.check(plan("2026-12-17", "2026-12-17").assign(e, "2026-12-17", code).build(),
                RuleSettings.defaults());
    }

    @Test
    void groupThatIsAllowedPasses() {
        assertThat(check(fk, nfk)).isEmpty();
        assertThat(check(helfer, nHelfer)).isEmpty();
        assertThat(check(verwaltung, a1)).isEmpty();
    }

    @Test
    void helferMayNotWorkAFachkraftCode() {
        assertThat(check(helfer, nfk)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("ALLOWED_GROUP");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-17"));
            assertThat(v.employeeId()).isEqualTo(helfer.id());
            assertThat(v.message()).isEqualTo("Helfer Eins (Helfer): NFK am Do 17.12. ist nur für Fachkraft");
        });
    }

    @Test
    void fachkraftMayFillAHelferPlace() {
        assertThat(check(fk, nHelfer)).isEmpty();
    }

    @Test
    void azubiMayWorkAHelferCode() {
        assertThat(check(azubi, nHelfer)).isEmpty();
    }

    @Test
    void azubiMayNotWorkAFachkraftCode() {
        assertThat(check(azubi, nfk)).extracting(Violation::message)
                .containsExactly("Azubi Eins (Azubi): NFK am Do 17.12. ist nur für Fachkraft");
    }

    @Test
    void helferMayNotWorkAnAzubiOnlyCode() {
        assertThat(check(helfer, allowing(F6, AZUBI))).hasSize(1);
    }

    @Test
    void otherGroupsOnlyWhereTicked() {
        assertThat(check(verwaltung, nHelfer)).hasSize(1);
        assertThat(check(helfer, a1)).extracting(Violation::message)
                .containsExactly("Helfer Eins (Helfer): A1 am Do 17.12. ist nur für Fachkraft, Verwaltung");
    }

    @Test
    void codeWithoutWhoMayWorkItIsNotChecked() {
        // as loaded from the legend: allowed = null ("to be set by PDL")
        assertThat(check(helfer, NFK)).isEmpty();
        assertThat(check(verwaltung, F6)).isEmpty();
    }

    @Test
    void absencesAndMarkersAreNotChecked() {
        assertThat(check(helfer, UR)).isEmpty();
        assertThat(check(helfer, X)).isEmpty();
        assertThat(check(noGroup, UR)).isEmpty();
    }

    @Test
    void missingGroupOnACareShiftIsReported() {
        assertThat(check(noGroup, F6)).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("GROUP_MISSING");
            assertThat(v.message()).isEqualTo("Ohne Gruppe: Gruppe fehlt – zählt nicht für F6 am Do 17.12.");
            assertThat(v.hint()).isEqualTo("Bitte Gruppe festlegen (Fachkraft, Helfer, Azubi, ...).");
        });
    }

    @Test
    void missingGroupOnAVerwaltungCodeIsNotReported() {
        // A1 does not count for care, so the group does not matter for the rules
        assertThat(check(noGroup, A1)).isEmpty();
    }
}
