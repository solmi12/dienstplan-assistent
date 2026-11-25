package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.tenant.TenantContext;

/**
 * Public API of the module: the legend of the current home, and the PDL's changes to it.
 * Every change is written to the audit log in the same transaction.
 */
@Service
public class ShiftCodeService {

    static final String AUDIT_ENTITY = "shift_code";

    private static final UUID NO_ID = new UUID(0, 0);
    private static final Comparator<ShiftCode> LEGEND_ORDER = Comparator
            .comparing(ShiftCode::getCategory)
            .thenComparing(ShiftCode::getStartTime, Comparator.nullsLast(Comparator.<LocalTime>naturalOrder()))
            .thenComparing(ShiftCode::getCode);

    private final ShiftCodeRepository repository;
    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    ShiftCodeService(ShiftCodeRepository repository, JdbcTemplate jdbc, AuditLog audit) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Codes of the current home valid on the given day, in legend order. Retired ones only if asked. */
    @Transactional(readOnly = true)
    public List<ShiftCodeDto> validOn(LocalDate day, boolean includeRetired) {
        return TenantContext.currentHome()
                .map(home -> {
                    Set<UUID> used = usedCodeIds(home);
                    return repository.findValidOn(home, day).stream()
                            .filter(s -> includeRetired || s.isActive())
                            .sorted(LEGEND_ORDER)
                            .map(s -> ShiftCodeDto.of(s, used.contains(s.getId())))
                            .toList();
                })
                .orElse(List.of());
    }

    @Transactional
    public ShiftCodeDto create(ShiftCodeRequest request) {
        UUID home = home();
        validate(request);
        if (repository.activeCodeExists(home, request.code(), request.validFrom(), NO_ID)) {
            throw conflict("Kürzel %s gibt es schon".formatted(request.code()));
        }
        ShiftCode created = repository.saveAndFlush(ShiftCode.create(home, request));
        ShiftCodeDto after = ShiftCodeDto.of(created, false);
        audit.record("CREATE", AUDIT_ENTITY, created.getId(), null, after);
        return after;
    }

    /**
     * Same "valid from" as the current version: changed in place, only if no plan uses it yet.
     * Later "valid from": the current version ends the day before, a new version starts (old plans keep
     * the old values).
     */
    @Transactional
    public ShiftCodeDto update(UUID id, ShiftCodeRequest request) {
        UUID home = home();
        validate(request);
        ShiftCode current = find(id);
        boolean used = isUsed(current);
        ShiftCodeDto before = ShiftCodeDto.of(current, used);
        if (current.getValidTo() != null) {
            throw conflict("Das ist eine alte Version (gültig bis %s). Bitte die aktuelle Version ändern."
                    .formatted(current.getValidTo()));
        }
        if (request.validFrom().isBefore(current.getValidFrom())) {
            throw badRequest("Gültig ab darf nicht vor %s liegen".formatted(current.getValidFrom()));
        }
        if (repository.activeCodeExists(home, request.code(), request.validFrom(), current.getId())) {
            throw conflict("Kürzel %s gibt es schon".formatted(request.code()));
        }
        if (request.validFrom().equals(current.getValidFrom())) {
            if (used) {
                throw conflict("Der Code wird in Plänen verwendet. Für eine Änderung bitte ein neues \"gültig ab\" wählen.");
            }
            current.apply(request);
            ShiftCodeDto after = ShiftCodeDto.of(repository.saveAndFlush(current), false);
            audit.record("UPDATE", AUDIT_ENTITY, current.getId(), before, after);
            return after;
        }
        current.endBefore(request.validFrom());
        repository.saveAndFlush(current);
        ShiftCode next = repository.saveAndFlush(ShiftCode.create(home, request));
        ShiftCodeDto after = ShiftCodeDto.of(next, false);
        audit.record("NEW_VERSION", AUDIT_ENTITY, next.getId(), before, after);
        return after;
    }

    /** Hidden from selection, kept in old plans. */
    @Transactional
    public ShiftCodeDto retire(UUID id) {
        ShiftCode code = find(id);
        boolean used = isUsed(code);
        ShiftCodeDto before = ShiftCodeDto.of(code, used);
        code.retire();
        ShiftCodeDto after = ShiftCodeDto.of(repository.saveAndFlush(code), used);
        audit.record("RETIRE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    @Transactional
    public ShiftCodeDto activate(UUID id) {
        ShiftCode code = find(id);
        boolean used = isUsed(code);
        if (repository.activeCodeExists(code.getHomeId(), code.getCode(), code.getValidFrom(), code.getId())) {
            throw conflict("Kürzel %s ist schon aktiv".formatted(code.getCode()));
        }
        ShiftCodeDto before = ShiftCodeDto.of(code, used);
        code.activate();
        ShiftCodeDto after = ShiftCodeDto.of(repository.saveAndFlush(code), used);
        audit.record("ACTIVATE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    /** A real delete, only if no plan ever used this code. Otherwise: retire. */
    @Transactional
    public void delete(UUID id) {
        ShiftCode code = find(id);
        if (isUsed(code)) {
            throw conflict("Der Code wird in Plänen verwendet und kann nicht gelöscht werden. Bitte ausmustern.");
        }
        ShiftCodeDto before = ShiftCodeDto.of(code, false);
        repository.delete(code);
        repository.flush();
        audit.record("DELETE", AUDIT_ENTITY, id, before, null);
    }

    // ---- helpers ----

    private UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    /** Row-level security hides other homes' codes, so they are simply "not found". */
    private ShiftCode find(UUID id) {
        UUID home = home();
        return repository.findById(id)
                .filter(s -> s.getHomeId().equals(home))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Schichtcode nicht gefunden"));
    }

    private boolean isUsed(ShiftCode code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM assignment WHERE shift_code_id = ?)", Boolean.class, code.getId()));
    }

    private Set<UUID> usedCodeIds(UUID home) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT DISTINCT shift_code_id FROM assignment WHERE home_id = ?", UUID.class, home));
    }

    private static void validate(ShiftCodeRequest request) {
        List<String> problems = request.problems();
        if (!problems.isEmpty()) {
            throw badRequest(String.join("; ", problems));
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
