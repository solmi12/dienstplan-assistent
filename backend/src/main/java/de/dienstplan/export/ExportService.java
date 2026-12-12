package de.dienstplan.export;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleService;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/** Builds the file of a month's plan or suggestion in memory; nothing is stored except the audit entry. */
@Service
class ExportService {

    /** The homes are in Germany: "erstellt am" in German time. */
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    enum Format {
        XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
        PDF("pdf", "application/pdf");

        final String extension;
        final String mediaType;

        Format(String extension, String mediaType) {
            this.extension = extension;
            this.mediaType = mediaType;
        }
    }

    record ExportFile(String fileName, String mediaType, byte[] bytes) {
    }

    private final ScheduleService schedules;
    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    ExportService(ScheduleService schedules, JdbcTemplate jdbc, AuditLog audit) {
        this.schedules = schedules;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /**
     * @param variant null = the month's plan, 1-3 = that suggestion (404 if missing, as the plan)
     * @param station null = all people; else a station of the home (also an inactive one; unknown = 400 field station)
     */
    @Transactional
    public ExportFile export(YearMonth month, Integer variant, UUID station, Format format) {
        PlanSheet.Station picked = station == null ? null : station(station);
        MonthPlan plan = variant == null ? schedules.month(month) : schedules.suggestion(month, variant);
        PlanSheet sheet = PlanSheet.of(plan, variant, picked, homeName(), LocalDateTime.now(ZONE));
        byte[] bytes = format == Format.PDF ? PdfWriter.write(sheet) : ExcelWriter.write(sheet);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("month", month.toString());
        after.put("format", format.extension);
        if (variant != null) {
            after.put("variant", variant);
        }
        if (picked != null) {
            after.put("station", picked.code());
        }
        audit.record("EXPORT", "schedule", plan.scheduleId(), null, after);
        String name = "Dienstplan-" + month + (picked == null ? "" : "-" + fileSafe(picked.code()))
                + (variant == null ? "" : "-Vorschlag-" + variant) + "." + format.extension;
        return new ExportFile(name, format.mediaType, bytes);
    }

    /** Row-level security: a station of another home is not found. */
    private PlanSheet.Station station(UUID id) {
        return jdbc.query("SELECT code, name FROM building WHERE id = ?",
                        (rs, n) -> new PlanSheet.Station(rs.getString("code"), rs.getString("name")), id)
                .stream().findFirst()
                .orElseThrow(() -> new FieldProblemException("station", "Diese Station gibt es nicht"));
    }

    /** Station codes are short letters as in plan cells; anything else becomes "_" in the file name. */
    static String fileSafe(String code) {
        return code.replaceAll("[^A-Za-z0-9ÄÖÜäöüß]", "_");
    }

    private String homeName() {
        UUID home = TenantContext.currentHome().orElse(null);
        if (home == null) {
            return null;
        }
        return jdbc.query("SELECT name FROM home WHERE id = ?", (rs, n) -> rs.getString("name"), home)
                .stream().findFirst().orElse(null);
    }
}
