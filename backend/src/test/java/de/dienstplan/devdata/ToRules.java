package de.dienstplan.devdata;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import db.devdata.LegendCsv;
import de.dienstplan.rules.Assignment;
import de.dienstplan.rules.Category;
import de.dienstplan.rules.Employee;
import de.dienstplan.rules.Plan;
import de.dienstplan.rules.QualificationGroup;
import de.dienstplan.rules.RuleSettings;
import de.dienstplan.rules.TimeRange;

/**
 * Translates a fake month into the real rules model, so the real rule check can run on it.
 * Group: Fachkraft qualifications -> FACHKRAFT, Pflegehilfskraft -> HELFER, Azubi -> AZUBI.
 * Codes keep the legend's hours; "who may work it" stays not set, as in the loaded legend.
 * Staffing: the fake home's TEST VALUES (FakeStaffing); a rule for both buildings = all buildings.
 */
final class ToRules {

    static final de.dienstplan.rules.Building AB = building(Building.AB);
    static final de.dienstplan.rules.Building NB = building(Building.NB);

    static Plan plan(FakePlan fake) {
        Map<Integer, Employee> employees = new HashMap<>();
        for (Worker w : fake.workers()) {
            employees.put(w.id(), employee(w));
        }
        Map<String, de.dienstplan.rules.ShiftCode> codes = new HashMap<>();
        List<Assignment> assignments = new ArrayList<>();
        for (Worker w : fake.workers()) {
            for (LocalDate day : fake.days()) {
                Entry e = fake.get(w, day);
                if (e != null) {
                    assignments.add(new Assignment(employees.get(w.id()), day,
                            codes.computeIfAbsent(e.code().code(), c -> code(e.code())),
                            e.building() == null ? null : id(e.building())));
                }
            }
        }
        List<LocalDate> days = fake.days();
        return new Plan(days.getFirst(), days.getLast(), List.of(AB, NB),
                List.copyOf(employees.values()), assignments);
    }

    static RuleSettings settings() {
        List<de.dienstplan.rules.Requirement> requirements = new ArrayList<>();
        for (Requirement r : FakeStaffing.REQUIREMENTS) {
            UUID building = r.buildings().size() == 1 ? id(r.buildings().iterator().next()) : null;
            for (DayOfWeek weekday : DayOfWeek.values()) {
                boolean weekend = weekday == DayOfWeek.SATURDAY || weekday == DayOfWeek.SUNDAY;
                requirements.add(new de.dienstplan.rules.Requirement(building, weekday,
                        Category.valueOf(r.category().name()), weekend ? r.weekendMin() : r.weekdayMin(),
                        r.minFachkraft()));
            }
        }
        return RuleSettings.defaults().withRequirements(requirements);
    }

    static UUID id(Worker w) {
        return uuid("worker-" + w.id());
    }

    private static Employee employee(Worker w) {
        QualificationGroup group = w.isFachkraft() ? QualificationGroup.FACHKRAFT
                : w.qualification() == Qualification.AZUBI ? QualificationGroup.AZUBI : QualificationGroup.HELFER;
        Set<UUID> buildings = w.buildings().stream().map(ToRules::id).collect(Collectors.toSet());
        return new Employee(id(w), w.name(), group, id(w.home()), buildings);
    }

    private static de.dienstplan.rules.ShiftCode code(ShiftCode c) {
        List<TimeRange> times = c.start() == null ? List.of() : List.of(new TimeRange(c.start(), c.end()));
        BigDecimal hours = c.hoursText().isEmpty() ? null : new BigDecimal(c.hoursText());
        return new de.dienstplan.rules.ShiftCode(c.code(), c.label(), Category.valueOf(c.category().name()), times,
                hours, c.countsForCare(), null, c.fixedEntry(), LegendCsv.blocksDay(c.code(), c.category().name()));
    }

    private static de.dienstplan.rules.Building building(Building b) {
        return new de.dienstplan.rules.Building(id(b), b.name(), b.label);
    }

    private static UUID id(Building b) {
        return uuid("building-" + b.name());
    }

    private static UUID uuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private ToRules() {
    }
}
