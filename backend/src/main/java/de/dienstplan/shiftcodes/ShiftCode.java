package de.dienstplan.shiftcodes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One version of one line of the legend (table shift_code, Flyway V1 + V4). */
@Entity
@Table(name = "shift_code")
class ShiftCode {

    /** MAIN = a shift or whole-day entry; MARKER = a mark like WF (Wunschfrei) or X (frei). */
    enum Kind { MAIN, MARKER }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "home_id", nullable = false)
    private UUID homeId;

    private String code;

    private String label;

    @Enumerated(EnumType.STRING)
    private ShiftCategory category;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    /** Second range of a split shift (GD), else null. */
    @Column(name = "start_time_2")
    private LocalTime startTime2;

    @Column(name = "end_time_2")
    private LocalTime endTime2;

    /** Pause as written in the legend; null = the legend shows none. */
    @Column(name = "break_min")
    private Integer breakMinutes;

    /** As written in the legend; null = the worker's daily target (Urlaub). */
    @Column(precision = 4, scale = 2)
    private BigDecimal hours;

    @Column(name = "counts_for_care")
    private boolean countsForCare;

    /** null = not set yet ("to be set by PDL"). */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "allowed_qualifications", columnDefinition = "text[]")
    private List<String> allowedQualifications;

    /** Fixed entry (Urlaub, Schule, Fortbildung): never changed by the planner. */
    private boolean locked;

    /** "Ganzer Tag – kein Dienst daneben" (Urlaub, Krank, Schule): no other shift that day. */
    @Column(name = "blocks_day")
    private boolean blocksDay;

    /** Building: one (buildingId), all (allBuildings), or not set yet (neither). */
    @Column(name = "building_id")
    private UUID buildingId;

    @Column(name = "all_buildings")
    private boolean allBuildings;

    /** false = retired: hidden from selection, kept in old plans. */
    private boolean active;

    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    protected ShiftCode() {
        // for JPA
    }

    /** A new, active code (or a new version of a code) for the given home. */
    static ShiftCode create(UUID homeId, ShiftCodeRequest request) {
        ShiftCode code = new ShiftCode();
        code.homeId = homeId;
        code.active = true;
        code.apply(request);
        return code;
    }

    /** Takes over every field of the request. kind and locked follow from the category, as in the legend seed. */
    void apply(ShiftCodeRequest r) {
        code = r.code();
        label = r.label();
        category = r.category();
        kind = r.category() == ShiftCategory.MARKER ? Kind.MARKER : Kind.MAIN;
        startTime = r.start();
        endTime = r.end();
        startTime2 = r.start2();
        endTime2 = r.end2();
        breakMinutes = r.breakMinutes();
        hours = r.hoursValue();
        countsForCare = r.isCountsForCare();
        allowedQualifications = r.allowedQualifications() == null ? null : new ArrayList<>(r.allowedQualifications());
        buildingId = r.buildingId();
        allBuildings = r.isAllBuildings();
        // Project plan: Urlaub, Schule and FW are fixed entries (categories ABWESEND, SCHULE);
        // Wunschfrei WF too, like Urlaub (user decision 2026-11-27).
        locked = r.category() == ShiftCategory.ABWESEND || r.category() == ShiftCategory.SCHULE
                || (r.category() == ShiftCategory.MARKER && WHOLE_DAY_MARKERS.contains(r.code()));
        blocksDay = r.blocksDay() != null ? r.blocksDay() : locked;
        validFrom = r.validFrom();
    }

    /** Markers that are fixed whole-day entries: WF "Wunsch Frei" (user decision 2026-11-27). */
    static final java.util.Set<String> WHOLE_DAY_MARKERS = java.util.Set.of("WF");

    /** This version ends the day before the next version starts. */
    void endBefore(LocalDate nextValidFrom) {
        validTo = nextValidFrom.minusDays(1);
    }

    void retire() {
        active = false;
    }

    void activate() {
        active = true;
    }

    UUID getId() { return id; }
    UUID getHomeId() { return homeId; }
    String getCode() { return code; }
    String getLabel() { return label; }
    ShiftCategory getCategory() { return category; }
    Kind getKind() { return kind; }
    LocalTime getStartTime() { return startTime; }
    LocalTime getEndTime() { return endTime; }
    LocalTime getStartTime2() { return startTime2; }
    LocalTime getEndTime2() { return endTime2; }
    Integer getBreakMinutes() { return breakMinutes; }
    BigDecimal getHours() { return hours; }
    boolean isCountsForCare() { return countsForCare; }
    List<String> getAllowedQualifications() { return allowedQualifications; }
    boolean isLocked() { return locked; }
    boolean isBlocksDay() { return blocksDay; }
    UUID getBuildingId() { return buildingId; }
    boolean isAllBuildings() { return allBuildings; }
    boolean isActive() { return active; }
    LocalDate getValidFrom() { return validFrom; }
    LocalDate getValidTo() { return validTo; }
}
