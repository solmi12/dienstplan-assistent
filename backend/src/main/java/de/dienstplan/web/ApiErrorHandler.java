package de.dienstplan.web;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Turns invalid requests into readable German problem details for every API.
 * <ul>
 *   <li>Field checks (@NotBlank, @Pattern, ...): detail = all messages joined, plus
 *       {@code errors: [{field, message}]} so a form can show each message next to its input.</li>
 *   <li>Unreadable values (unknown group, bad date, ...): detail names the field and, for a fixed
 *       list, the allowed values.</li>
 *   <li>{@link FieldProblemException} (checks only a service can do, e.g. "Station nicht gefunden"):
 *       the same shape, the technical path only in errors[].field.</li>
 * </ul>
 * Replaces Spring Boot's default handler (which only says "Invalid request content.").
 */
@RestControllerAdvice
class ApiErrorHandler extends ResponseEntityExceptionHandler {

    /** One invalid field. {@code field} is the JSON path, e.g. "name" or "contract.hours". */
    record FieldProblem(String field, String message) {
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldProblem(e.getField(), message(e)))
                .sorted(Comparator.comparing(FieldProblem::field).thenComparing(FieldProblem::message))
                .toList();
        String detail = ex.getBindingResult().getGlobalErrors().isEmpty()
                ? errors.stream().map(FieldProblem::message).distinct().collect(Collectors.joining("; "))
                : "Ungültige Anfrage";
        return badRequest(detail, errors);
    }

    /** A field only the service could check: clean detail, path only in errors[].field. */
    @ExceptionHandler(FieldProblemException.class)
    ResponseEntity<Object> handleFieldProblem(FieldProblemException ex) {
        return badRequest(ex.getMessage(), List.of(new FieldProblem(ex.field(), ex.fieldMessage())));
    }

    /** Several fields only the service could check (e.g. the answers of an import). */
    @ExceptionHandler(FieldProblemsException.class)
    ResponseEntity<Object> handleFieldProblems(FieldProblemsException ex) {
        return badRequest(ex.getMessage(),
                ex.problems().stream().map(p -> new FieldProblem(p.field(), p.message())).toList());
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        MismatchedInputException mismatch = mismatchIn(ex);
        if (mismatch != null && !mismatch.getPath().isEmpty()) {
            String field = path(mismatch);
            String detail = unreadable(field, mismatch);
            return badRequest(detail, List.of(new FieldProblem(field, detail)));
        }
        return badRequest("Die Anfrage ist kein gültiges JSON", List.of());
    }

    /** Upload without the expected part, e.g. no "file" (Excel import). */
    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(MissingServletRequestPartException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = "file".equals(ex.getRequestPartName()) ? "Bitte eine Datei auswählen"
                : "Teil \"%s\" fehlt".formatted(ex.getRequestPartName());
        return badRequest(detail, List.of(new FieldProblem(ex.getRequestPartName(), detail)));
    }

    /** Upload bigger than spring.servlet.multipart.max-file-size. */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE,
                "Die Datei ist zu groß (höchstens 10 MB)");
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(problem);
    }

    /** Jackson's error knows the field. It is not always the deepest cause (bad date: DateTimeParseException). */
    private static MismatchedInputException mismatchIn(Throwable ex) {
        for (Throwable t = ex; t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof MismatchedInputException mismatch) {
                return mismatch;
            }
        }
        return null;
    }

    private static String unreadable(String field, MismatchedInputException ex) {
        Class<?> type = ex.getTargetType();
        String value = ex instanceof InvalidFormatException invalid ? " \"" + invalid.getValue() + "\"" : "";
        if (type != null && type.isEnum()) {
            String allowed = Arrays.stream(type.getEnumConstants()).map(Object::toString)
                    .collect(Collectors.joining(", "));
            return "%s: ungültiger Wert%s. Erlaubt: %s".formatted(field, value, allowed);
        }
        return "%s: ungültiger Wert%s".formatted(field, value);
    }

    /** JSON path of the bad value: "group", "contract.period", "allowedQualifications[1]". */
    private static String path(JacksonException ex) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference ref : ex.getPath()) {
            if (ref.getPropertyName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(ref.getPropertyName());
            } else if (ref.getIndex() >= 0) {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    private static String message(FieldError error) {
        return error.getDefaultMessage() != null ? error.getDefaultMessage() : error.getField() + ": ungültig";
    }

    private static ResponseEntity<Object> badRequest(String detail, List<FieldProblem> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }
}
