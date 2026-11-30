package de.dienstplan.replacement;

import static de.dienstplan.rules.QualificationGroup.FACHKRAFT;
import static de.dienstplan.rules.QualificationGroup.HELFER;
import static de.dienstplan.rules.QualificationGroup.VERWALTUNG;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import de.dienstplan.replacement.ReplacementFinder.Candidate;
import de.dienstplan.replacement.ReplacementFinder.DayResult;
import de.dienstplan.replacement.ReplacementFinder.Kind;
import de.dienstplan.replacement.ReplacementFinder.Reason;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Building;
import de.dienstplan.rules.CanOnly;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.Requirement;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.TimeRange;
import de.dienstplan.rules.Violation;

/**
 * December 2026; Do 17.12. is the absent day. Codes copied from the real legend (docs/shift-codes.csv);
 * people, staffing numbers, balances and weights are invented TEST VALUES.
 */
class ReplacementFinderTest {

    static final Building AB = new Building(UUID.randomUUID(), "AB", "Altbau");
    static final ShiftCode F6 = code("F6", Category.FRUEH, "06:15", "13:45", "7.00", true, false);
    static final ShiftCode S = code("S", Category.SPAET, "13:35", "20:45", "6.67", true, false);
    static final ShiftCode A3 = code("A3", Category.VERWALTUNG, "08:00", "16:30", "8.00", false, false);
    static final ShiftCode X = code("X", Category.MARKER, "12:00", "12:00", null, false, false);
    static final ShiftCode WF = code("WF", Category.MARKER, "12:00", "12:00", null, false, true);
    static final ShiftCode UR = code("UR", Category.ABWESEND, "08:00", "08:00", null, false, true);
    static final String DAY = "2026-12-17";

    private final ReplacementFinder finder = new ReplacementFinder();

    private final Employee fiona = person("Fachkraft, Fiona", FACHKRAFT);   // absent
    private final Employee hans = person("Helfer, Hans", HELFER);           // works F6 that day too
    private final List<Assignment> entries = new ArrayList<>();
    private final List<Employee> candidates = new ArrayList<>();
    private final Map<UUID, BigDecimal> saldo = new HashMap<>();
    private final Map<UUID, Set<Category>> likes = new HashMap<>();
    private RuleSettings settings = RuleSettings.defaults()
            .withRequirements(List.of(new Requirement(AB.id(), Category.FRUEH, 1, 1, null, null)));
    private Function<Violation, Integer> weights = v -> null;

    ReplacementFinderTest() {
        assign(fiona, DAY, F6);
        assign(hans, DAY, F6);
    }

    // ---- who fits ----

    @Test
    void fachkraftFillsTheGapAndRanksBeforeAHelfer() {
        Employee fritz = candidate("Fachkraft, Fritz", FACHKRAFT, "-10");
        Employee hilde = candidate("Helfer, Hilde", HELFER, "-10");

        DayResult day = findOne();

        assertThat(day.shift().code()).isEqualTo(F6);
        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Fritz", "Helfer, Hilde");
        Candidate first = day.candidates().getFirst();
        assertThat(first.rank()).isEqualTo(1);
        assertThat(first.fillsStaffing()).isTrue();
        assertThat(first.penalty()).isZero();
        assertThat(first.newSaldo()).isEqualByComparingTo("-3.00");
        assertThat(first.reasons()).containsExactly(
                new Reason(Kind.OK, "Keine Regel verletzt"),
                new Reason(Kind.OK, "Besetzung wieder erfüllt"),
                new Reason(Kind.OK, "Saldo danach: -3,00 h"));
        Candidate second = day.candidates().get(1);
        assertThat(second.fillsStaffing()).isFalse();
        assertThat(second.reasons()).contains(new Reason(Kind.MINUS, "Bleibt offen: Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1"));
        assertThat(fritz.id()).isNotEqualTo(hilde.id());
    }

    @Test
    void someoneWorkingThatDayIsExcluded() {
        Employee fred = candidate("Fachkraft, Fred", FACHKRAFT, "0");
        assign(fred, DAY, S);
        Employee vera = candidate("Verwaltung, Vera", VERWALTUNG, "0");

        DayResult day = findOne();

        assertThat(day.candidates()).isEmpty();
        assertThat(day.excluded()).extracting(x -> x.employee().name() + ": " + x.reasons()).containsExactly(
                "Fachkraft, Fred: [Hat am Do 17.12. schon Dienst S]",
                "Verwaltung, Vera: [Gruppe Verwaltung – zählt nicht für Pflegedienste]");
        assertThat(vera).isNotNull();
    }

    @Test
    void someoneNotActiveThatDayIsNeitherCandidateNorExcluded() {
        Employee left = candidate("Fachkraft, Fred", FACHKRAFT, "0");
        candidates.remove(left);
        candidates.add(left.withActiveDates(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-16")));
        Employee starts = candidate("Fachkraft, Frida", FACHKRAFT, "0");
        candidates.remove(starts);
        candidates.add(starts.withActiveDates(LocalDate.parse("2026-12-18"), null));
        Employee lastDay = candidate("Fachkraft, Fritz", FACHKRAFT, "0");
        candidates.remove(lastDay);
        candidates.add(lastDay.withActiveDates(LocalDate.parse("2026-01-01"), LocalDate.parse(DAY)));

        DayResult day = findOne();

        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Fritz");
        assertThat(day.excluded()).isEmpty();
    }

    @Test
    void hardViolationExcludesWithTheRuleText() {
        Employee fred = candidate("Fachkraft, Fred", FACHKRAFT, "0");
        assign(fred, "2026-12-16", S); // ends 20:45, F6 starts 06:15: 9,5 h rest

        DayResult day = findOne();

        assertThat(day.excluded()).singleElement().satisfies(x -> assertThat(x.reasons()).containsExactly(
                "Fachkraft, Fred: nur 9,5 h Ruhezeit zwischen S (Mi 16.12.) und F6 (Do 17.12.), mindestens 11 h"));
    }

    @Test
    void wunschfreiStaysAndExcludesButFreiIsReplaced() {
        Employee wanda = candidate("Fachkraft, Wanda", FACHKRAFT, "0");
        assign(wanda, DAY, WF);
        Employee xaver = candidate("Fachkraft, Xaver", FACHKRAFT, "0");
        assign(xaver, DAY, X);

        DayResult day = findOne();

        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Xaver");
        assertThat(day.excluded()).singleElement().satisfies(x -> {
            assertThat(x.employee()).isEqualTo(wanda);
            assertThat(x.reasons()).containsExactly("Fachkraft, Wanda: WF am Do 17.12. ist ein ganzer Tag, aber auch F6 eingetragen");
        });
    }

    @Test
    void violationsAlreadyInThePlanDoNotCount() {
        // Hans already has too short a rest in the saved plan: not the candidate's fault
        assign(hans, "2026-12-16", S);
        candidate("Fachkraft, Fritz", FACHKRAFT, "0");

        assertThat(findOne().candidates().getFirst().reasons().getFirst()).isEqualTo(new Reason(Kind.OK, "Keine Regel verletzt"));
    }

    // ---- kann nur, questions ----

    @Test
    void confirmedKannNurIsTheVeryLastOption() {
        Employee spaet = candidate("Fachkraft, Sina", FACHKRAFT, "-20")
                .withCanOnly(new CanOnly(EnumSet.of(Category.SPAET), true));
        replaceCandidate(spaet);
        candidate("Helfer, Hilde", HELFER, "0"); // does not even fill the Fachkraft gap, still before Sina

        DayResult day = findOne();

        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Helfer, Hilde", "Fachkraft, Sina");
        Candidate last = day.candidates().getLast();
        assertThat(last.lastResort()).isTrue();
        assertThat(last.reasons().getFirst()).isEqualTo(new Reason(Kind.ASK, "Kann nur Spät – nur im Notfall, PDL entscheidet"));
    }

    @Test
    void unconfirmedKannNurIsAQuestion() {
        Employee spaet = candidate("Fachkraft, Sina", FACHKRAFT, "0")
                .withCanOnly(new CanOnly(EnumSet.of(Category.SPAET, Category.NACHT), false));
        replaceCandidate(spaet);

        Candidate c = findOne().candidates().getFirst();
        assertThat(c.lastResort()).isFalse();
        assertThat(c.reasons()).contains(new Reason(Kind.ASK, "Bitte bestätigen: Kann Fachkraft, Sina auch Früh?"));
    }

    @Test
    void missingGroupIsAQuestionAndFillsNothing() {
        candidate("Ohne, Olga", null, "0");

        Candidate c = findOne().candidates().getFirst();
        assertThat(c.fillsStaffing()).isFalse();
        assertThat(c.reasons()).contains(new Reason(Kind.ASK, "Gruppe fehlt – bitte festlegen"),
                new Reason(Kind.MINUS, "Bleibt offen: Do 17.12., Früh Altbau: keine Fachkraft, mindestens 1"));
    }

    @Test
    void withoutAStaffingLineForTheShiftThereIsNoGapToFill() {
        // staffing is set only for another station (as in the dev home: lines for TS, not for AB)
        Building ts = new Building(UUID.randomUUID(), "TS", "Test");
        settings = settings.withRequirements(List.of(new Requirement(ts.id(), Category.FRUEH, 1, 2, null, null)));
        candidate("Ohne, Olga", null, "0");

        Candidate c = findOne().candidates().getFirst();
        assertThat(c.fillsStaffing()).isTrue();
        assertThat(c.reasons()).noneMatch(r -> r.text().startsWith("Bleibt offen") || r.text().equals("Besetzung wieder erfüllt"));
        assertThat(c.reasons()).contains(new Reason(Kind.ASK, "Gruppe fehlt – bitte festlegen"));
    }

    @Test
    void shiftWithoutStationIsTriedWithoutStation() {
        entries.clear();
        entries.add(new Assignment(fiona, LocalDate.parse(DAY), F6, null));
        entries.add(new Assignment(hans, LocalDate.parse(DAY), F6, AB.id()));
        Building nb = new Building(UUID.randomUUID(), "NB", "Neubau");
        Employee nina = new Employee(UUID.randomUUID(), "Fachkraft, Nina", FACHKRAFT, nb.id(), Set.of(nb.id()));
        candidates.add(nina);
        saldo.put(nina.id(), BigDecimal.ZERO);

        DayResult day = findOne();

        assertThat(day.shift().buildingId()).isNull();
        // no station: ALLOWED_BUILDING does not apply; Altbau staffing never counted Fiona's entry, so its gap stays
        Candidate c = day.candidates().getFirst();
        assertThat(c.employee()).isEqualTo(nina);
        assertThat(c.fillsStaffing()).isTrue();
        assertThat(c.reasons()).noneMatch(r -> r.text().startsWith("Bleibt offen"));
    }

    @Test
    void missingBalanceIsAQuestionAndRanksAfterKnownSaldo() {
        Employee unknown = candidate("Fachkraft, Anna", FACHKRAFT, null);
        candidate("Fachkraft, Zora", FACHKRAFT, "5");

        DayResult day = findOne();

        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Zora", "Fachkraft, Anna");
        Candidate last = day.candidates().getLast();
        assertThat(last.employee()).isEqualTo(unknown);
        assertThat(last.newSaldo()).isNull();
        assertThat(last.reasons()).contains(new Reason(Kind.ASK, "Stundenkonto für Dezember 2026 fehlt – Saldo unbekannt"));
        assertThat(day.candidates().getFirst().reasons()).contains(new Reason(Kind.MINUS, "Saldo danach: +12,00 h"));
    }

    // ---- ranking ----

    @Test
    void saldoClosestToZeroWins() {
        candidate("Fachkraft, Plus", FACHKRAFT, "2");     // after: +9
        candidate("Fachkraft, Minus", FACHKRAFT, "-10");  // after: -3

        assertThat(findOne().candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Minus", "Fachkraft, Plus");
    }

    @Test
    void softViolationsCostTheirWeight() {
        settings = settings.withStrengths(Map.of("REST_TIME", Strength.SOFT));
        weights = v -> v.rule().equals("REST_TIME") ? 3 : null;
        Employee tired = candidate("Fachkraft, Fred", FACHKRAFT, "0");
        assign(tired, "2026-12-16", S);
        candidate("Fachkraft, Zora", FACHKRAFT, "10"); // worse Saldo, but no penalty

        DayResult day = findOne();

        assertThat(day.candidates()).extracting(c -> c.employee().name()).containsExactly("Fachkraft, Zora", "Fachkraft, Fred");
        Candidate fred = day.candidates().getLast();
        assertThat(fred.penalty()).isEqualTo(3);
        assertThat(fred.reasons()).contains(new Reason(Kind.MINUS,
                "Fachkraft, Fred: nur 9,5 h Ruhezeit zwischen S (Mi 16.12.) und F6 (Do 17.12.), mindestens 11 h (weich, Gewicht 3)"));
    }

    @Test
    void softViolationWithoutWeightIsAQuestion() {
        settings = settings.withStrengths(Map.of("REST_TIME", Strength.SOFT));
        Employee tired = candidate("Fachkraft, Fred", FACHKRAFT, "0");
        assign(tired, "2026-12-16", S);

        Candidate c = findOne().candidates().getFirst();
        assertThat(c.penalty()).isZero();
        assertThat(c.reasons()).anyMatch(r -> r.kind() == Kind.ASK && r.text().endsWith("– Gewicht fehlt, bitte unter Regeln festlegen"));
    }

    @Test
    void lieberIsShownNotARule() {
        Employee frueh = candidate("Fachkraft, Fritz", FACHKRAFT, "0");
        likes.put(frueh.id(), Set.of(Category.FRUEH));
        Employee spaet = candidate("Fachkraft, Sven", FACHKRAFT, "0");
        likes.put(spaet.id(), Set.of(Category.NACHT, Category.SPAET));

        DayResult day = findOne();

        assertThat(day.candidates()).hasSize(2);
        assertThat(reasonsOf(day, frueh)).contains(new Reason(Kind.OK, "Lieber Früh"));
        assertThat(reasonsOf(day, spaet)).contains(new Reason(Kind.MINUS, "Lieber Spät und Nacht"));
    }

    // ---- days ----

    @Test
    void dayWithoutAShiftSaysSo() {
        assign(fiona, "2026-12-18", X);
        candidate("Fachkraft, Fritz", FACHKRAFT, "0");

        List<DayResult> days = finder.find(input(Set.of(LocalDate.parse("2026-12-18"), LocalDate.parse("2026-12-19"))));

        assertThat(days).extracting(DayResult::note).containsExactly("Kein Dienst (X)", "Kein Dienst eingetragen");
        assertThat(days).allSatisfy(d -> assertThat(d.shift()).isNull());
    }

    @Test
    void severalDaysComeInDateOrderAndDaysOutsideTheMonthAreSkipped() {
        assign(fiona, "2026-12-03", S);
        candidate("Fachkraft, Fritz", FACHKRAFT, "0");

        List<DayResult> days = finder.find(input(Set.of(LocalDate.parse(DAY), LocalDate.parse("2026-12-03"),
                LocalDate.parse("2027-01-04"))));

        assertThat(days).extracting(DayResult::date).containsExactly(LocalDate.parse("2026-12-03"), LocalDate.parse(DAY));
        assertThat(days.getFirst().shift().code()).isEqualTo(S);
    }

    @Test
    void minusCountsDuplicates() {
        Violation v = new Violation("MIN_STAFF", Strength.HARD, LocalDate.parse(DAY), null, AB.id(), "x");
        assertThat(ReplacementFinder.minus(List.of(v, v), List.of(v))).containsExactly(v);
    }

    @Test
    void hoursText() {
        assertThat(ReplacementFinder.hours(new BigDecimal("-3.5"))).isEqualTo("-3,50 h");
        assertThat(ReplacementFinder.hours(new BigDecimal("4.25"))).isEqualTo("+4,25 h");
        assertThat(ReplacementFinder.hours(BigDecimal.ZERO)).isEqualTo("0,00 h");
    }

    // ---- helpers ----

    private DayResult findOne() {
        List<DayResult> days = finder.find(input(Set.of(LocalDate.parse(DAY))));
        assertThat(days).hasSize(1);
        return days.getFirst();
    }

    private ReplacementFinder.Input input(Set<LocalDate> days) {
        List<Employee> people = new ArrayList<>(List.of(fiona, hans));
        Plan month = new Plan(LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), List.of(AB), people, entries);
        return new ReplacementFinder.Input(month, fiona, days, candidates, settings, weights, saldo, likes);
    }

    private Employee candidate(String name, QualificationGroup group, String balance) {
        Employee e = person(name, group);
        candidates.add(e);
        if (balance != null) {
            saldo.put(e.id(), new BigDecimal(balance));
        }
        return e;
    }

    /** After {@link Employee#withCanOnly}: the list holds the changed person. */
    private void replaceCandidate(Employee changed) {
        candidates.replaceAll(e -> e.id().equals(changed.id()) ? changed : e);
    }

    private void assign(Employee e, String date, ShiftCode code) {
        entries.add(new Assignment(e, LocalDate.parse(date), code, code.countsForCare() ? AB.id() : null));
    }

    private static List<Reason> reasonsOf(DayResult day, Employee e) {
        return day.candidates().stream().filter(c -> c.employee().id().equals(e.id())).findFirst().orElseThrow().reasons();
    }

    private static Employee person(String name, QualificationGroup group) {
        return new Employee(UUID.randomUUID(), name, group, AB.id(), Set.of(AB.id()));
    }

    private static ShiftCode code(String code, Category category, String start, String end, String hours, boolean care,
                                  boolean wholeDay) {
        return new ShiftCode(code, code, category, List.of(new TimeRange(LocalTime.parse(start), LocalTime.parse(end))),
                hours == null ? null : new BigDecimal(hours), care, null, wholeDay, wholeDay);
    }
}
