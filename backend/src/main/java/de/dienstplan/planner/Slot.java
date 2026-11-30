package de.dienstplan.planner;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

import de.dienstplan.rules.Employee;

/**
 * One open place: day, station line (null = whole home), shift kind, Fachkraft or Helfer place, and the code
 * it is filled with. The solver picks the person; null = the place stays open.
 * {@link #candidates} are only people who may take it at all (active that day, free that day, group and
 * station fit), so the search stays small.
 */
@PlanningEntity
public class Slot {

    private int id;
    private LocalDate day;
    private UUID lineBuildingId;
    private SlotGroup group;
    private SlotCode code;
    private List<Employee> candidates;

    @PlanningVariable(valueRangeProviderRefs = "candidates", allowsUnassigned = true)
    private Employee employee;

    /** For Timefold (cloning). */
    public Slot() {
    }

    Slot(int id, LocalDate day, UUID lineBuildingId, SlotGroup group, SlotCode code, List<Employee> candidates) {
        this.id = id;
        this.day = day;
        this.lineBuildingId = lineBuildingId;
        this.group = group;
        this.code = code;
        this.candidates = List.copyOf(candidates);
    }

    @ValueRangeProvider(id = "candidates")
    public List<Employee> getCandidates() {
        return candidates;
    }

    public Employee getEmployee() {
        return employee;
    }

    public void setEmployee(Employee employee) {
        this.employee = employee;
    }

    public int getId() {
        return id;
    }

    public LocalDate getDay() {
        return day;
    }

    public UUID getLineBuildingId() {
        return lineBuildingId;
    }

    public SlotGroup getGroup() {
        return group;
    }

    public SlotCode getCode() {
        return code;
    }

    /** The station of the entry: the line's station, or for a whole-home line the person's home station. */
    UUID buildingFor(Employee e) {
        return lineBuildingId != null ? lineBuildingId : e.homeBuildingId();
    }
}
