package de.dienstplan.devdata;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.dienstplan.planner.PlanGenerator;
import de.dienstplan.planner.SlotCode;
import de.dienstplan.planner.SlotCodes;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.ShiftCode;
import de.dienstplan.rules.Strength;
import de.dienstplan.rules.Violation;

/**
 * The planner (M6 step 1) on a fake month of the 30 invented workers: every care shift is taken out, everything
 * else (Frei, Urlaub, Wunschfrei, Schule, Verwaltung) stays fixed. The solver must fill the minimum staffing
 * again with no hard violation of the real rule check. Staffing numbers are the fake home's TEST VALUES.
 */
class PlanGeneratorFakeTest {

    private static final Set<Category> SHIFTS = Set.of(Category.FRUEH, Category.SPAET, Category.NACHT, Category.GETEILT);

    @BeforeAll
    static void legendPresent() {
        org.junit.jupiter.api.Assumptions.assumeTrue(db.devdata.LegendCsv.available(),
                "docs/shift-codes.csv not present (git-ignored): tests with the real legend skipped");
    }

    @ParameterizedTest(name = "{0}, seed {1}")
    @CsvSource({"2026-12, 42", "2027-02, 1"})
    void fillsAFakeMonthWithoutHardViolationsAndKeepsTheFixedEntries(String month, long seed) {
        Plan full = ToRules.plan(FakeDataGenerator.generate(YearMonth.parse(month), seed));
        RuleSettings settings = ToRules.settings();
        List<Assignment> fixed = full.assignments().stream().filter(a -> !isCareShift(a)).toList();

        Map<SlotCodes.Key, String> chosen = SlotCodes.mostUsed(full.assignments());
        Map<String, ShiftCode> byCode = new HashMap<>();
        full.assignments().forEach(a -> byCode.put(a.code().code(), a.code()));
        PlanGenerator.CodeChoice codes = (day, kind, group) -> {
            String code = chosen.get(new SlotCodes.Key(kind, group));
            return code == null ? null : new SlotCode(UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)), byCode.get(code));
        };

        long start = System.nanoTime();
        PlanGenerator.Result result = new PlanGenerator().generate(new PlanGenerator.Input(YearMonth.parse(month),
                full.buildings(), full.employees(), fixed, settings, v -> null, codes, Duration.ofSeconds(30)));
        System.out.printf("planner: %d generated, %d open, %d ms%n", result.generated().size(), result.open().size(),
                (System.nanoTime() - start) / 1_000_000);

        assertThat(result.violations()).filteredOn(v -> v.strength() == Strength.HARD).extracting(Violation::message).isEmpty();
        assertThat(result.open()).isEmpty();
        // fixed entries stay: nobody gets a place on a day with a fixed entry, and only care codes are generated
        Set<String> fixedDays = new HashSet<>();
        fixed.forEach(a -> fixedDays.add(a.employee().id() + "|" + a.date()));
        assertThat(result.generated()).noneMatch(g -> fixedDays.contains(g.employee().id() + "|" + g.day()));
        assertThat(result.generated()).allMatch(g -> SHIFTS.contains(g.code().code().category()));
    }

    private static boolean isCareShift(Assignment a) {
        return a.code().countsForCare() && a.code().isWorkingTime() && SHIFTS.contains(a.code().category());
    }
}
