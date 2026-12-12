package de.dienstplan.export;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.dienstplan.web.FieldProblemException;

@RestController
@RequestMapping("/api/schedules")
class ExportController {

    private final ExportService service;

    ExportController(ExportService service) {
        this.service = service;
    }

    /**
     * Download of the month's plan (no variant) or of suggestion 1-3, as format=xlsx or pdf. Built for this request
     * and sent as an attachment; never stored. 404 if the month has no plan or no such suggestion. station = id of a
     * station: only its people (home station there or an entry on it).
     */
    @GetMapping("/{month}/export")
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    ResponseEntity<byte[]> export(@PathVariable String month, @RequestParam(defaultValue = "xlsx") String format,
                                  @RequestParam(required = false) Integer variant,
                                  @RequestParam(required = false) String station) {
        YearMonth m = parse(month);
        ExportService.Format f = switch (format.toLowerCase(Locale.ROOT)) {
            case "xlsx", "excel" -> ExportService.Format.XLSX;
            case "pdf" -> ExportService.Format.PDF;
            default -> throw new FieldProblemException("format", "Format bitte „xlsx“ oder „pdf“");
        };
        if (variant != null && (variant < 1 || variant > 3)) {
            throw new FieldProblemException("variant", "Vorschlag 1 bis 3");
        }
        ExportService.ExportFile file = service.export(m, variant, stationId(station), f);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }

    private static UUID stationId(String station) {
        if (station == null || station.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(station);
        } catch (IllegalArgumentException e) {
            throw new FieldProblemException("station", "Diese Station gibt es nicht");
        }
    }

    private static YearMonth parse(String month) {
        try {
            return YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
