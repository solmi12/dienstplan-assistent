package de.dienstplan.importer;

import java.io.IOException;
import java.io.InputStream;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.dienstplan.web.FieldProblemException;

/**
 * Import of a plan: an Excel (standard layout, or any layout the PDL shows), or photos / PDF read by the AI. Only the
 * PDL imports.
 */
@RestController
@RequestMapping("/api/imports")
class ImportController {

    private final ImportPreviewService previews;
    private final ImportService imports;
    private final LegendCodeService legendCodes;

    ImportController(ImportPreviewService previews, ImportService imports, LegendCodeService legendCodes) {
        this.previews = previews;
        this.imports = imports;
        this.legendCodes = legendCodes;
    }

    /**
     * Photos / PDF: the PDL approves or rejects the codes the AI found in the document's legend (the preview's
     * codeSuggestions). Approved = saved as new shift codes of the home (all or nothing, an existing code is never
     * overwritten); rejected = the old UNKNOWN_CODE question is left. Answers the preview again from the kept reading
     * (no second AI call). 400 = a decision is invalid (field decisions[i].…) or the reading is gone (readingId),
     * 409 = the code was created meanwhile.
     */
    @PostMapping(path = "/code-suggestions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('PDL')")
    ImportPreview decideCodeSuggestions(@RequestBody CodeDecisions decisions) {
        return legendCodes.decide(decisions, month(decisions.month()));
    }

    /**
     * Reads the plan and shows what would be imported, with the questions for the PDL. Saves nothing.
     * A file the reader cannot use still answers 200, with problems and canImport=false.
     * One button for every kind: the backend picks the reader by file type.
     *
     * @param files     multipart field "file": ONE Excel (.xlsx/.xls), or one or more photos (JPG, PNG, WebP, GIF)
     *                  and/or PDF of ONE plan (read by the AI; the answer has a readingId)
     * @param readingId instead of the pictures: the readingId of an earlier preview (e.g. with the month answered);
     *                  the pictures are not read again
     * @param month     optional, e.g. 2026-12: the PDL's answer when the plan names no month
     * @param layout    optional part "layout", JSON (application/json), Excel only: {@link LayoutDto}, where
     *                  everything is (the PDL's answer to LAYOUT_MISSING); without it the app finds the layout itself
     * @param sheet     optional, Excel only: show this sheet in the preview's "sheet" (only without layout; the
     *                  reading is the same), so the PDL can look at another sheet before showing the layout; unknown =
     *                  400 "sheet"
     */
    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('PDL')")
    ImportPreview preview(@RequestParam(name = "file", required = false) List<MultipartFile> files,
                          @RequestParam(name = "readingId", required = false) UUID readingId,
                          @RequestParam(name = "month", required = false) String month,
                          @RequestPart(name = "layout", required = false) LayoutDto layout,
                          @RequestParam(name = "sheet", required = false) String sheet) throws IOException {
        if (readingId != null) {
            return previews.previewReading(readingId, month(month));
        }
        Upload upload = upload(files);
        if (upload.pictures() != null) {
            return previews.previewPictures(upload.pictures(), month(month));
        }
        try (InputStream in = upload.excel().getInputStream()) {
            return previews.preview(in, month(month), layout, sheet);
        }
    }

    /**
     * Saves the month with the PDL's answers (all or nothing) and returns the rule check of it.
     * 400 = answers missing or invalid (field = question id), 409 = file or data changed since the preview.
     *
     * @param files     the same Excel as for the preview (field "file"); for photos / PDF send readingId instead
     * @param readingId the readingId of the photo / PDF preview
     * @param answers   part "answers", JSON (application/json): {@link ImportAnswers}
     * @param layout    optional part "layout", Excel only: the same layout as for the preview
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PDL')")
    ImportResult importMonth(@RequestParam(name = "file", required = false) List<MultipartFile> files,
                             @RequestParam(name = "readingId", required = false) UUID readingId,
                             @RequestParam(name = "month", required = false) String month,
                             @RequestPart("answers") ImportAnswers answers,
                             @RequestPart(name = "layout", required = false) LayoutDto layout) throws IOException {
        if (readingId != null) {
            return imports.importReading(readingId, month(month), answers);
        }
        Upload upload = upload(files);
        if (upload.pictures() != null) {
            throw new FieldProblemException("readingId",
                    "Fotos und PDF bitte zuerst ansehen (Vorschau), dann mit deren readingId importieren");
        }
        return imports.importMonth(upload.excel().getBytes(), month(month), answers, layout,
                upload.excel().getOriginalFilename());
    }

    /** What was uploaded: one Excel, or the pictures of one plan (never both). */
    private record Upload(MultipartFile excel, List<PlanVision.Picture> pictures) {
    }

    private static Upload upload(List<MultipartFile> files) throws IOException {
        List<MultipartFile> given = files == null ? List.of() : files.stream().filter(f -> !f.isEmpty()).toList();
        if (given.isEmpty()) {
            throw new FieldProblemException("file", files == null || files.isEmpty()
                    ? "Bitte eine Datei auswählen" : "Die Datei ist leer");
        }
        if (given.size() == 1 && isExcel(given.getFirst())) {
            return new Upload(given.getFirst(), null);
        }
        List<PlanVision.Picture> pictures = new ArrayList<>();
        for (MultipartFile f : given) {
            String type = pictureType(f);
            if (type == null) {
                throw new FieldProblemException("file", isExcel(f)
                        ? "Bitte nur eine Excel-Datei auf einmal, ohne Fotos"
                        : "„%s“: bitte Excel (.xlsx, .xls), PDF oder Fotos (JPG, PNG, WebP, GIF) hochladen"
                                .formatted(f.getOriginalFilename()));
            }
            pictures.add(new PlanVision.Picture(type, f.getBytes()));
        }
        return new Upload(null, pictures);
    }

    private static boolean isExcel(MultipartFile f) {
        String name = lower(f.getOriginalFilename());
        return name.endsWith(".xlsx") || name.endsWith(".xls");
    }

    /** The media type the AI gets, from the file name (the browser's content type is not always set), or null. */
    static String pictureType(MultipartFile f) {
        String name = lower(f.getOriginalFilename());
        String type = lower(f.getContentType());
        if (name.endsWith(".pdf") || type.equals("application/pdf")) {
            return "application/pdf";
        }
        if (name.endsWith(".jpg") || name.endsWith(".jpeg") || type.equals("image/jpeg")) {
            return "image/jpeg";
        }
        if (name.endsWith(".png") || type.equals("image/png")) {
            return "image/png";
        }
        if (name.endsWith(".webp") || type.equals("image/webp")) {
            return "image/webp";
        }
        if (name.endsWith(".gif") || type.equals("image/gif")) {
            return "image/gif";
        }
        return null;
    }

    private static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    private static YearMonth month(String month) {
        try {
            return month == null || month.isBlank() ? null : YearMonth.parse(month.strip());
        } catch (DateTimeParseException e) {
            throw new FieldProblemException("month", "Monat bitte als Jahr-Monat angeben, z. B. 2026-12");
        }
    }
}
