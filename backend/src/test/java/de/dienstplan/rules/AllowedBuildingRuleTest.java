package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.TestPlan.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** 2026-12-24 is a Thursday. */
class AllowedBuildingRuleTest {

    private final AllowedBuildingRule rule = new AllowedBuildingRule();
    private final Employee onlyAltbau = employee("Graf, Michael", HELFER, AB);
    private final Employee both = employee("Beide, Berta", HELFER, AB, NB);

    private List<Violation> check(TestPlan plan) {
        return rule.check(plan.build(), RuleSettings.defaults());
    }

    private static TestPlan day() {
        return plan("2026-12-24", "2026-12-24");
    }

    @Test
    void homeBuildingIsFine() {
        assertThat(check(day().at(onlyAltbau, "2026-12-24", F1, AB.id()))).isEmpty();
    }

    @Test
    void otherBuildingIsAViolation() {
        assertThat(check(day().at(onlyAltbau, "2026-12-24", F1, NB.id()))).singleElement().satisfies(v -> {
            assertThat(v.rule()).isEqualTo("ALLOWED_BUILDING");
            assertThat(v.strength()).isEqualTo(Strength.HARD);
            assertThat(v.date()).isEqualTo(LocalDate.parse("2026-12-24"));
            assertThat(v.employeeId()).isEqualTo(onlyAltbau.id());
            assertThat(v.buildingId()).isEqualTo(NB.id());
            assertThat(v.message()).isEqualTo("Graf, Michael: F1 im Neubau am Do 24.12., darf nur im Altbau arbeiten");
        });
    }

    @Test
    void addedBuildingIsFine() {
        assertThat(check(day().at(both, "2026-12-24", F1, NB.id()))).isEmpty();
    }

    @Test
    void entriesWithoutBuildingAreNotChecked() {
        assertThat(check(day().at(onlyAltbau, "2026-12-24", UR, null))).isEmpty();
        assertThat(check(day().at(onlyAltbau, "2026-12-24", A3, null))).isEmpty();
    }

    @Test
    void personWithoutBuildingsIsNotChecked() {
        Employee none = new Employee(UUID.randomUUID(), "Ohne, Haus", HELFER, null, Set.of());
        assertThat(check(day().at(none, "2026-12-24", F1, NB.id()))).isEmpty();
    }

    @Test
    void severalAllowedBuildingsAreNamed() {
        Building third = new Building(UUID.randomUUID(), "HB", "Hinterbau");
        Plan plan = new Plan(LocalDate.parse("2026-12-24"), LocalDate.parse("2026-12-24"), List.of(AB, NB, third),
                List.of(both), List.of(new Assignment(both, LocalDate.parse("2026-12-24"), F1, third.id())));
        assertThat(rule.check(plan, RuleSettings.defaults())).extracting(Violation::message)
                .containsExactly("Beide, Berta: F1 im Hinterbau am Do 24.12., darf nur im Altbau und Neubau arbeiten");
    }
}
