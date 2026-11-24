package de.dienstplan.rules;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

/**
 * A plan to check: all days from {@code from} to {@code to} (inclusive), the home's buildings and
 * employees, and the assignments. A day without assignments is still checked (e.g. for staffing).
 */
public record Plan(LocalDate from, LocalDate to, List<Building> buildings, List<Employee> employees,
                   List<Assignment> assignments) {

    public Plan {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("Plan ends before it starts: " + from + " - " + to);
        }
        buildings = List.copyOf(buildings);
        employees = List.copyOf(employees);
        assignments = List.copyOf(assignments);
    }

    public Stream<LocalDate> days() {
        return from.datesUntil(to.plusDays(1));
    }

    public List<Assignment> assignmentsOf(Employee employee) {
        return assignments.stream().filter(a -> a.employee().id().equals(employee.id())).toList();
    }
}
