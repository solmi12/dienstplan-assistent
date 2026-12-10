package de.dienstplan.export;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.schedules.ScheduleDtos.MonthPlan;
import de.dienstplan.schedules.ScheduleService;
import de.dienstplan.tenant.TenantContext;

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

    /** @param variant null = the month's plan, 1-3 = that suggestion (404 if missing, as the plan) */
    @Transactional
    public ExportFile export(YearMonth month, Integer variant, Format format) {
        MonthPlan plan = variant == null ? schedules.month(month) : schedules.suggestion(month, variant);
        PlanSheet sheet = PlanSheet.of(plan, variant, homeName(), LocalDateTime.now(ZONE));
        byte[] bytes = format == Format.PDF ? PdfWriter.write(sheet) : ExcelWriter.write(sheet);
        audit.record("EXPORT", "schedule", plan.scheduleId(), null, variant == null
                ? Map.of("month", month.toString(), "format", format.extension)
                : Map.of("month", month.toString(), "format", format.extension, "variant", variant));
        String name = "Dienstplan-" + month + (variant == null ? "" : "-Vorschlag-" + variant) + "." + format.extension;
        return new ExportFile(name, format.mediaType, bytes);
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
