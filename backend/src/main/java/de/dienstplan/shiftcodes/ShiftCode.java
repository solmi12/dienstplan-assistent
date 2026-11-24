package de.dienstplan.shiftcodes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One version of one line of the legend (table shift_code, Flyway V1). Read-only for now. */
@Entity
@Table(name = "shift_code")
class ShiftCode {

    /** MAIN = a shift or whole-day entry; MARKER = a mark like WF (Wunschfrei) or X (frei). */
    enum Kind { MAIN, MARKER }

    @Id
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

    @Column(name = "break_min")
    private int breakMinutes;

    /** As written in the legend; null = the worker's daily target (Urlaub). */
    @Column(precision = 4, scale = 2)
    private BigDecimal hours;

    @Column(name = "counts_for_care")
    private boolean countsForCare;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "allowed_qualifications", columnDefinition = "text[]")
    private List<String> allowedQualifications;

    /** Fixed entry (Urlaub, Schule, Fortbildung): never changed by the planner. */
    private boolean locked;

    @Column(name = "building_id")
    private UUID buildingId;

    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    protected ShiftCode() {
        // for JPA
    }

    UUID getId() { return id; }
    UUID getHomeId() { return homeId; }
    String getCode() { return code; }
    String getLabel() { return label; }
    ShiftCategory getCategory() { return category; }
    Kind getKind() { return kind; }
    LocalTime getStartTime() { return startTime; }
    LocalTime getEndTime() { return endTime; }
    int getBreakMinutes() { return breakMinutes; }
    BigDecimal getHours() { return hours; }
    boolean isCountsForCare() { return countsForCare; }
    List<String> getAllowedQualifications() { return allowedQualifications; }
    boolean isLocked() { return locked; }
    UUID getBuildingId() { return buildingId; }
    LocalDate getValidFrom() { return validFrom; }
    LocalDate getValidTo() { return validTo; }
}
