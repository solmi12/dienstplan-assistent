package de.dienstplan.rules;

import static de.dienstplan.rules.QualificationGroup.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Small builder for rule tests: a mini legend, two buildings, and readable plans. */
final class TestPlan {

    static final Building AB = new Building(UUID.randomUUID(), "AB", "Altbau");
    static final Building NB = new Building(UUID.randomUUID(), "NB", "Neubau");

    static final Set<QualificationGroup> ALL = Set.of(FACHKRAFT, HELFER, AZUBI);
    static final ShiftCode F6 = code("F6", "Frühdienst", Category.FRUEH, "06:15", "13:45", "7.00", true, ALL, false);
    static final ShiftCode S = code("S", "Spätdienst", Category.SPAET, "13:45", "21:15", "7.00", true, ALL, false);
    static final ShiftCode SLA = code("SLa", "Spätdienst lang", Category.SPAET, "13:00", "21:30", "8.00", true, ALL, false);
    static final ShiftCode N = code("N", "Nachtdienst", Category.NACHT, "20:45", "06:45", "10.00", true, Set.of(FACHKRAFT, HELFER), false);
    static final ShiftCode NFK = code("NFK", "Nachtdienst Fachkraft", Category.NACHT, "20:45", "06:45", "10.00", true, Set.of(FACHKRAFT), false);
    static final ShiftCode A1 = code("A1", "Verwaltung PDL", Category.VERWALTUNG, "08:00", "16:30", "8.00", false, Set.of(FACHKRAFT), false);
    static final ShiftCode UR = code("UR", "Urlaub", Category.ABWESEND, null, null, null, false, ALL, true);
    static final ShiftCode X = code("X", "Frei", Category.MARKER, null, null, "0.00", false, ALL, false);

    private final LocalDate from;
    private final LocalDate to;
    private final List<Employee> employees = new ArrayList<>();
    private final List<Assignment> assignments = new ArrayList<>();

    private TestPlan(LocalDate from, LocalDate to) {
        this.from = from;
        this.to = to;
    }

    /** A plan for the given days, e.g. plan("2026-12-01", "2026-12-07"). */
    static TestPlan plan(String from, String to) {
        return new TestPlan(LocalDate.parse(from), LocalDate.parse(to));
    }

    static Employee employee(String name, QualificationGroup qualification, Building home, Building... alsoIn) {
        Set<UUID> buildings = new java.util.HashSet<>();
        buildings.add(home.id());
        for (Building b : alsoIn) {
            buildings.add(b.id());
        }
        return new Employee(UUID.randomUUID(), name, qualification, home.id(), buildings);
    }

    TestPlan with(Employee... people) {
        employees.addAll(List.of(people));
        return this;
    }

    /** Assigns a code; care shifts go to the employee's home building unless {@link #at} is used. */
    TestPlan assign(Employee employee, String date, ShiftCode code) {
        UUID building = code.countsForCare() ? employee.homeBuildingId() : null;
        return at(employee, date, code, building);
    }

    TestPlan at(Employee employee, String date, ShiftCode code, UUID buildingId) {
        if (!employees.contains(employee)) {
            employees.add(employee);
        }
        assignments.add(new Assignment(employee, LocalDate.parse(date), code, buildingId));
        return this;
    }

    Plan build() {
        return new Plan(from, to, List.of(AB, NB), employees, assignments);
    }

    static ShiftCode code(String code, String label, Category category, String start, String end, String hours,
                          boolean care, Set<QualificationGroup> allowed, boolean locked) {
        return new ShiftCode(code, label, category, start == null ? null : LocalTime.parse(start),
                end == null ? null : LocalTime.parse(end), hours == null ? null : new BigDecimal(hours),
                care, allowed, locked);
    }
}
