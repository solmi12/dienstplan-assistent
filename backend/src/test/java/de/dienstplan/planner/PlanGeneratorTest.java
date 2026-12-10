package de.dienstplan.planner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.Requirement;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.TimeRange;
import de.dienstplan.rules.Violation;

/**
 * Small invented homes, February 2027 (28 days). F6 / UR as in the legend; people and staffing are TEST VALUES.
 * The weekend rule is off here: these tests are about places, the fake month test covers all rules together.
 */
class PlanGeneratorTest {

    static final Building AB = new Building(UUID.randomUUID(), "AB", "Altbau");
    static final ShiftCode F6 = new ShiftCode("F6", "Frühdienst", Category.FRUEH,
            List.of(new TimeRange(LocalTime.of(6, 15), LocalTime.of(13, 45))), new BigDecimal("7.00"), true, null, false, false);
    static final ShiftCode UR = new ShiftCode("UR", "Urlaub (GW)", Category.ABWESEND,
            List.of(new TimeRange(LocalTime.of(8, 0), LocalTime.of(8, 0))), null, false, null, true, true);
    static final SlotCode F6_CODE = new SlotCode(UUID.randomUUID(), F6);
    static final YearMonth FEBRUARY = YearMonth.of(2027, 2);

    private final PlanGenerator generator = new PlanGenerator();
    private final List<Assignment> fixed = new ArrayList<>();
    private RuleSettings settings = RuleSettings.defaults().withInactiveRules(Set.of("WEEKENDS"));

    private static Employee person(String name, QualificationGroup group) {
        return new Employee(UUID.randomUUID(), name, group, AB.id(), Set.of(AB.id()));
    }

    private PlanGenerator.Result run(List<Employee> people, int minFachkraft, int minHelfer) {
        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, minFachkraft, minHelfer)));
        return generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB), people, fixed, settings, v -> null,
                (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3)));
    }

    @Test
    void tooFewPeopleLeaveOpenPlacesInsteadOfFailing() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        PlanGenerator.Result result = run(List.of(fiona), 1, 0);

        // F6 every day keeps rest time and hours (no "max days in a row" rule set here), so one Fachkraft fills all 28
        assertThat(result.open()).isEmpty();
        assertThat(result.generated()).hasSize(28).allMatch(g -> g.employee().equals(fiona) && g.buildingId().equals(AB.id()));

        PlanGenerator.Result twoPerDay = run(List.of(fiona), 2, 0);
        assertThat(twoPerDay.open()).hasSize(28).allMatch(o -> o.group() == SlotGroup.FACHKRAFT && o.kind() == Category.FRUEH);
        assertThat(twoPerDay.violations()).filteredOn(v -> v.rule().equals("MIN_FACHKRAFT")).hasSize(28);
    }

    @Test
    void fixedEntriesStayAndCountForTheStaffing() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        Employee fritz = person("Fachkraft, Fritz", QualificationGroup.FACHKRAFT);
        LocalDate first = FEBRUARY.atDay(1);
        fixed.add(new Assignment(fiona, first, UR, null));
        fixed.add(new Assignment(fritz, first.plusDays(1), F6, AB.id()));

        PlanGenerator.Result result = run(List.of(fiona, fritz), 1, 0);

        assertThat(result.open()).isEmpty();
        assertThat(result.generated()).hasSize(27); // day 2 is already staffed by the fixed F6
        assertThat(result.generated()).noneMatch(g -> g.day().equals(first.plusDays(1)));
        assertThat(result.generated()).filteredOn(g -> g.day().equals(first)).singleElement()
                .satisfies(g -> assertThat(g.employee()).isEqualTo(fritz)); // Fiona has Urlaub
        assertThat(result.violations()).filteredOn(v -> v.strength() == Strength.HARD).isEmpty();
    }

    @Test
    void onlyPeopleActiveThatDayAndOfAFittingGroup() {
        Employee leaves = person("Geht, Gerda", QualificationGroup.FACHKRAFT)
                .withActiveDates(LocalDate.of(2020, 1, 1), FEBRUARY.atDay(14));
        Employee starts = person("Kommt, Kurt", QualificationGroup.FACHKRAFT).withActiveDates(FEBRUARY.atDay(15), null);
        Employee helfer = person("Helfer, Hans", QualificationGroup.HELFER);
        Employee azubi = person("Azubi, Anna", QualificationGroup.AZUBI);
        Employee verwaltung = person("Verwaltung, Vera", QualificationGroup.VERWALTUNG);

        PlanGenerator.Result result = run(List.of(leaves, starts, helfer, azubi, verwaltung), 1, 0);

        assertThat(result.open()).isEmpty();
        assertThat(result.generated()).allMatch(g -> g.employee().isActiveOn(g.day())
                && g.employee().qualification() == QualificationGroup.FACHKRAFT);
        assertThat(result.violations()).filteredOn(v -> v.strength() == Strength.HARD).extracting(Violation::message).isEmpty();
    }

    @Test
    void helferPlacesTakeHelferAzubisAndFachkraefte() {
        Employee hans = person("Helfer, Hans", QualificationGroup.HELFER);
        Employee anna = person("Azubi, Anna", QualificationGroup.AZUBI);
        PlanGenerator.Result result = run(List.of(hans, anna), 0, 2);
        assertThat(result.open()).isEmpty();
        assertThat(result.generated()).hasSize(56);

        settings = settings.withAzubiCountsAsHelfer(false);
        assertThat(run(List.of(hans, anna), 0, 2).open()).hasSize(28); // Anna does not count: one place stays open each day
    }

    @Test
    void unconfirmedKannNurOnlyWhenNobodyElseFits() {
        Employee ute = person("Unbestätigt, Ute", QualificationGroup.FACHKRAFT)
                .withCanOnly(new de.dienstplan.rules.CanOnly(java.util.EnumSet.of(Category.SPAET), false));
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);

        PlanGenerator.Result both = run(List.of(ute, fiona), 1, 0);
        assertThat(both.generated()).hasSize(28).allMatch(g -> g.employee().equals(fiona));
        assertThat(both.ask()).isZero();
        assertThat(both.hard()).isZero();

        // only Ute: she fills the places, every one is a question for the PDL, not a hard violation
        PlanGenerator.Result onlyUte = run(List.of(ute), 1, 0);
        assertThat(onlyUte.open()).isEmpty();
        assertThat(onlyUte.ask()).isEqualTo(28);
        assertThat(onlyUte.hard()).isZero();
        assertThat(onlyUte.violations()).filteredOn(v -> v.rule().equals("CAN_ONLY")).hasSize(28)
                .allMatch(v -> v.strength() == Strength.HARD); // the rule check itself reports them as before
    }

    @Test
    void lieberSendsTheEarlyPlacesToWhoDoesNotPreferAnotherShift() {
        Employee sina = person("Spät-lieber, Sina", QualificationGroup.FACHKRAFT);
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        PlanGenerator.Wishes likes = PlanGenerator.Wishes.likes(java.util.Map.of(sina.id(), Set.of(Category.SPAET)), 3);

        PlanGenerator.Result both = runWithLikes(List.of(sina, fiona), likes);
        assertThat(both.generated()).hasSize(28).allMatch(g -> g.employee().equals(fiona) && !g.againstLikes());
        assertThat(both.softPenalty()).isZero();

        // only Sina: she still fills every place (a wish never leaves a place open), each one marked and weighted
        PlanGenerator.Result onlySina = runWithLikes(List.of(sina), likes);
        assertThat(onlySina.open()).isEmpty();
        assertThat(onlySina.generated()).hasSize(28).allMatch(PlanGenerator.Generated::againstLikes);
        assertThat(onlySina.softPenalty()).isEqualTo(28 * 3);
        assertThat(onlySina.violations()).isEmpty(); // the rule check never reports "lieber"
    }

    @Test
    void lieberIncludingTheShiftCostsNothing() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        PlanGenerator.Wishes likes = PlanGenerator.Wishes.likes(java.util.Map.of(fiona.id(), Set.of(Category.FRUEH, Category.SPAET)), 5);
        PlanGenerator.Result result = runWithLikes(List.of(fiona), likes);
        assertThat(result.generated()).hasSize(28).noneMatch(PlanGenerator.Generated::againstLikes);
        assertThat(result.softPenalty()).isZero();
    }

    private PlanGenerator.Result runWithLikes(List<Employee> people, PlanGenerator.Wishes likes) {
        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, 1, 0)));
        return generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB), people, fixed, settings, v -> null,
                (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3), Set.of(), likes));
    }

    @Test
    void homeStationWishKeepsPeopleOnTheirStation() {
        Building nb = new Building(UUID.randomUUID(), "NB", "Neubau");
        Employee nina = new Employee(UUID.randomUUID(), "Neubau, Nina", QualificationGroup.FACHKRAFT, nb.id(), Set.of(nb.id()));
        Employee fiona = new Employee(UUID.randomUUID(), "Altbau, Fiona", QualificationGroup.FACHKRAFT, AB.id(),
                Set.of(AB.id(), nb.id())); // may also work in the Neubau
        PlanGenerator.Wishes wishes = new PlanGenerator.Wishes(java.util.Map.of(), 0, 2);

        PlanGenerator.Result both = runOn(nb, List.of(fiona, nina), wishes);
        assertThat(both.generated()).hasSize(28).allMatch(g -> g.employee().equals(nina) && !g.otherStation());
        assertThat(both.softPenalty()).isZero();

        // only Fiona: she still fills the Neubau places, each marked and weighted
        PlanGenerator.Result onlyFiona = runOn(nb, List.of(fiona), wishes);
        assertThat(onlyFiona.open()).isEmpty();
        assertThat(onlyFiona.generated()).hasSize(28).allMatch(g -> g.otherStation() && g.buildingId().equals(nb.id()));
        assertThat(onlyFiona.softPenalty()).isEqualTo(28 * 2);

        // a whole-home place takes the person's home station: never another station
        PlanGenerator.Result wholeHome = runOn(null, List.of(fiona), wishes);
        assertThat(wholeHome.generated()).hasSize(28).noneMatch(PlanGenerator.Generated::otherStation);
        assertThat(wholeHome.softPenalty()).isZero();
    }

    private PlanGenerator.Result runOn(Building station, List<Employee> people, PlanGenerator.Wishes wishes) {
        List<Building> stations = station == null ? List.of(AB) : List.of(AB, station);
        settings = settings.withRequirements(List.of(new Requirement(station == null ? null : station.id(), Category.FRUEH, 1, 0)));
        return generator.generate(new PlanGenerator.Input(FEBRUARY, stations, people, fixed, settings, v -> null,
                (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3), Set.of(), wishes));
    }

    @Test
    void openPlaceWithoutCodeIsNamed() {
        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.NACHT, 1, 0)));
        assertThatThrownBy(() -> generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB),
                        List.of(person("F, F", QualificationGroup.FACHKRAFT)), fixed, settings, v -> null,
                        (day, kind, group) -> null, Duration.ofSeconds(1))))
                .isInstanceOfSatisfying(PlanGenerator.MissingCodeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(Category.NACHT);
                    assertThat(e.group()).isEqualTo(SlotGroup.FACHKRAFT);
                });
    }

    @Test
    void aLaterVariantAvoidsTheEarlierPlacementsWhereItCostsNothing() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        Employee fritz = person("Fachkraft, Fritz", QualificationGroup.FACHKRAFT);
        PlanGenerator.Result first = run(List.of(fiona, fritz), 1, 0);
        assertThat(first.hard()).isZero();

        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, 1, 0)));
        PlanGenerator.Result second = generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB), List.of(fiona, fritz),
                fixed, settings, v -> null, (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3),
                PlanGenerator.placements(first)));

        // the same quality, but every day the other person
        assertThat(second.hard()).isZero();
        assertThat(second.open()).isEmpty();
        assertThat(second.softPenalty()).isEqualTo(first.softPenalty());
        assertThat(PlanGenerator.placements(second)).hasSize(28).doesNotContainAnyElementsOf(PlanGenerator.placements(first));
    }

    @Test
    void avoidingNeverBeatsARealRule() {
        // only Fiona may work: the second variant repeats her rather than leaving places open
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        PlanGenerator.Result first = run(List.of(fiona), 1, 0);
        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, 1, 0)));
        PlanGenerator.Result second = generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB), List.of(fiona),
                fixed, settings, v -> null, (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3),
                PlanGenerator.placements(first)));
        assertThat(second.open()).isEmpty();
        assertThat(PlanGenerator.placements(second)).isEqualTo(PlanGenerator.placements(first));
    }

    private PlanGenerator.Result runIdeal(List<Employee> people, int minFachkraft, int idealFachkraft) {
        settings = settings.withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, minFachkraft, 0, idealFachkraft, null)));
        return generator.generate(new PlanGenerator.Input(FEBRUARY, List.of(AB), people, fixed, settings, v -> null,
                (day, kind, group) -> kind == Category.FRUEH ? F6_CODE : null, Duration.ofSeconds(3)));
    }

    @Test
    void betterNumbersAreFilledWhenPeopleAreThere() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        Employee fritz = person("Fachkraft, Fritz", QualificationGroup.FACHKRAFT);
        PlanGenerator.Result result = runIdeal(List.of(fiona, fritz), 1, 2);

        assertThat(result.generated()).hasSize(56);
        assertThat(result.open()).isEmpty();
        assertThat(result.violations()).filteredOn(v -> v.rule().equals("IDEAL_STAFF")).isEmpty();
        assertThat(result.softPenalty()).isZero();
    }

    @Test
    void aMissingBetterPlaceIsSoftAndNotAnOpenPlace() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        PlanGenerator.Result result = runIdeal(List.of(fiona), 1, 2);

        assertThat(result.generated()).hasSize(28);
        assertThat(result.open()).isEmpty();
        assertThat(result.hard()).isZero();
        assertThat(result.violations()).filteredOn(v -> v.rule().equals("IDEAL_STAFF")).hasSize(28)
                .allMatch(v -> v.strength() == Strength.SOFT);
        // one missing person a day × weight 1
        assertThat(result.softPenalty()).isEqualTo(28);
    }

    @Test
    void betterNumbersSwitchedOffAreNotPlanned() {
        settings = settings.withInactiveRules(Set.of("WEEKENDS", "IDEAL_STAFF"));
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        Employee fritz = person("Fachkraft, Fritz", QualificationGroup.FACHKRAFT);
        assertThat(runIdeal(List.of(fiona, fritz), 1, 2).generated()).hasSize(28);
    }

    @Test
    void placesGoToWhoIsBelowSoll() {
        Employee fiona = person("Fachkraft, Fiona", QualificationGroup.FACHKRAFT);
        Employee fritz = person("Fachkraft, Fritz", QualificationGroup.FACHKRAFT);
        // Fiona is already 40 hours over (Saldo VM +40, Soll 28); Fritz needs 28 × F6 = 196 hours. TEST VALUES.
        settings = settings.withSollDeviation(new BigDecimal("10")).withHoursTargets(java.util.Map.of(
                fiona.id(), new de.dienstplan.rules.HoursTarget(FEBRUARY, new BigDecimal("28"), new BigDecimal("40")),
                fritz.id(), new de.dienstplan.rules.HoursTarget(FEBRUARY, new BigDecimal("196"), BigDecimal.ZERO)));
        PlanGenerator.Result result = run(List.of(fiona, fritz), 1, 0);

        assertThat(result.generated()).hasSize(28).allMatch(g -> g.employee().equals(fritz));
        assertThat(result.violations()).filteredOn(v -> v.rule().equals("HOURS_NEAR_SOLL")).singleElement()
                .satisfies(v -> assertThat(v.employeeId()).isEqualTo(fiona.id())); // her carried-over plus stays
    }

    @Test
    void nothingOpenNoSolving() {
        assertThat(run(List.of(), 0, 0).generated()).isEmpty();
    }
}
