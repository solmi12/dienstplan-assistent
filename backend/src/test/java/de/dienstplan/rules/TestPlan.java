package de.dienstplan.rules;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Builder for rule tests. The codes are copied from the real legend (docs/shift-codes.csv), values as
 * written there. "Allowed qualifications" are not set (null), as in the legend ("to be set by PDL");
 * locked follows the project plan (Urlaub, Schule, FW are fixed entries); "ganzer Tag" = locked, except FW.
 */
final class TestPlan {

    static final Building AB = new Building(UUID.randomUUID(), "AB", "Altbau");
    static final Building NB = new Building(UUID.randomUUID(), "NB", "Neubau");

    //                                    code   name                      category              times                       hours   care   locked
    static final ShiftCode F6  = code("F6",  "Frühdienst",             Category.FRUEH,      "06:15-13:45",               "7.00",  true,  false);
    static final ShiftCode F1  = code("F1",  "Frühdienst",             Category.FRUEH,      "07:00-12:00",               "5.00",  true,  false);
    static final ShiftCode S   = code("S",   "Spätdienst",             Category.SPAET,      "13:35-20:45",               "6.67",  true,  false);
    static final ShiftCode S2  = code("S2",  "Spätdienst",             Category.SPAET,      "17:45-20:45",               "3.00",  true,  false);
    static final ShiftCode S13 = code("S13", "Spätdienst ohne Pause",  Category.SPAET,      "17:00-21:15",               "4.25",  true,  false);
    static final ShiftCode SLA = code("SLa", "Spät Lang",              Category.SPAET,      "13:00-21:30",               "8.00",  true,  false);
    static final ShiftCode N   = code("N",   "Nachtdienst Hilfskraft", Category.NACHT,      "20:00-06:45",               "10.00", true,  false);
    static final ShiftCode NFK = code("NFK", "Nacht Fachkraft",        Category.NACHT,      "20:45-06:45",               "10.00", true,  false);
    static final ShiftCode GD  = code("GD",  "Geteilter Dienst",       Category.GETEILT,    "06:45-10:45|15:00-20:45",   "9.75",  true,  false);
    static final ShiftCode A1  = code("A1",  "Administration Früh",    Category.VERWALTUNG, "06:15-14:00",               "7.25",  false, false);
    static final ShiftCode A3  = code("A3",  "Administration Normal",  Category.VERWALTUNG, "08:00-16:30",               "8.00",  false, false);
    static final ShiftCode UR  = code("UR",  "Urlaub (GW)",            Category.ABWESEND,   "08:00-08:00",               null,    false, true);
    static final ShiftCode X   = code("X",   "Frei",                   Category.MARKER,     "12:00-12:00",               null,    false, false);
    /** Wunschfrei is a fixed whole-day entry like Urlaub (user decision 2026-11-27). */
    static final ShiftCode WF  = code("WF",  "Wunsch Frei",            Category.MARKER,     "12:00-12:00",               null,    false, true);
    static final ShiftCode KAL = code("Kal", "Krank außerhalb Lfz",    Category.ABWESEND,   "12:00-12:00",               null,    false, true);
    static final ShiftCode SAF = code("SAF", "Schule Anerkennung Fachkräfte", Category.SCHULE, "08:00-16:30",         "8.00",  false, true);
    /** FW may go together with a shift (user decision 2026-11-25): not a whole day. */
    static final ShiftCode FW  = notWholeDay(code("FW", "Fort- und Weiterbildung (intern)", Category.ABWESEND, "12:00-12:00", null, false, true));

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

    /** An invented test person (never a real name). */
    static Employee employee(String name, QualificationGroup qualification, Building home, Building... alsoIn) {
        Set<UUID> buildings = new HashSet<>();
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

    /** The same code with "who may work it" set, as the PDL would on the Dienste page (test settings). */
    static ShiftCode allowing(ShiftCode code, QualificationGroup... groups) {
        return new ShiftCode(code.code(), code.label(), code.category(), code.times(), code.hours(),
                code.countsForCare(), Set.of(groups), code.locked(), code.blocksDay());
    }

    /** The same code with "Ganzer Tag – kein Dienst daneben" turned off. */
    static ShiftCode notWholeDay(ShiftCode code) {
        return new ShiftCode(code.code(), code.label(), code.category(), code.times(), code.hours(),
                code.countsForCare(), code.allowed(), code.locked(), false);
    }

    /** times as in the CSV: "06:15-13:45" or "06:45-10:45|15:00-20:45". */
    static ShiftCode code(String code, String label, Category category, String times, String hours,
                          boolean care, boolean locked) {
        List<TimeRange> ranges = new ArrayList<>();
        for (String range : times.split("\\|")) {
            String[] t = range.split("-");
            ranges.add(new TimeRange(LocalTime.parse(t[0]), LocalTime.parse(t[1])));
        }
        return new ShiftCode(code, label, category, ranges, hours == null ? null : new BigDecimal(hours),
                care, null, locked, locked);
    }
}
