package de.dienstplan.importer;

import java.io.IOException;
import java.io.InputStream;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.dienstplan.web.FieldProblemException;

/** Excel import of a plan (standard layout, or any layout the PDL shows). Only the PDL imports. */
@RestController
@RequestMapping("/api/imports")
class ImportController {

    private final ImportPreviewService previews;
    private final ImportService imports;

    ImportController(ImportPreviewService previews, ImportService imports) {
        this.previews = previews;
        this.imports = imports;
    }

    /**
     * Reads the file and shows what would be imported, with the questions for the PDL. Saves nothing.
     * A file the reader cannot use still answers 200, with problems and canImport=false.
     *
     * @param file  the .xlsx or .xls (multipart field "file")
     * @param month  optional, e.g. 2026-12: the PDL's answer when the file names no month
     * @param layout optional part "layout", JSON (application/json): {@link LayoutDto}, where everything is
     *               (the PDL's answer to LAYOUT_MISSING); without it the app finds the layout itself
     * @param sheet  optional: show this sheet in the preview's "sheet" (only without layout; the reading is the
     *               same), so the PDL can look at another sheet before showing the layout; unknown = 400 "sheet"
     */
    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('PDL')")
    ImportPreview preview(@RequestParam("file") MultipartFile file,
                          @RequestParam(name = "month", required = false) String month,
                          @RequestPart(name = "layout", required = false) LayoutDto layout,
                          @RequestParam(name = "sheet", required = false) String sheet) throws IOException {
        if (file.isEmpty()) {
            throw new FieldProblemException("file", "Die Datei ist leer");
        }
        try (InputStream in = file.getInputStream()) {
            return previews.preview(in, month(month), layout, sheet);
        }
    }

    /**
     * Saves the month with the PDL's answers (all or nothing) and returns the rule check of it.
     * 400 = answers missing or invalid (field = question id), 409 = file or data changed since the preview.
     *
     * @param answers part "answers", JSON (application/json): {@link ImportAnswers}
     * @param layout  optional part "layout": the same layout as for the preview
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    ImportResult importMonth(@RequestParam("file") MultipartFile file,
                             @RequestParam(name = "month", required = false) String month,
                             @RequestPart("answers") ImportAnswers answers,
                             @RequestPart(name = "layout", required = false) LayoutDto layout) throws IOException {
        if (file.isEmpty()) {
            throw new FieldProblemException("file", "Die Datei ist leer");
        }
        return imports.importMonth(file.getBytes(), month(month), answers, layout, file.getOriginalFilename());
    }

    private static YearMonth month(String month) {
        try {
            return month == null || month.isBlank() ? null : YearMonth.parse(month.strip());
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
