package de.dienstplan.rulecheck;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.rules.Strength;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemsException;

/**
 * The rule settings page: the whole catalogue as valid on a day, defaults where the PDL saved nothing.
 * A change applies from a date on: the setting before it ends the day before, so old plans keep
 * the rules they were made with. Every change is written to the audit log.
 */
@Service
class RuleSettingsService {

    static final String AUDIT_ENTITY = "rule";

    private final RuleSettingsRepository repository;
    private final AuditLog audit;

    RuleSettingsService(RuleSettingsRepository repository, AuditLog audit) {
        this.repository = repository;
        this.audit = audit;
    }

    /** Every catalogue entry, in catalogue order. */
    @Transactional(readOnly = true)
    public List<RuleSettingDto> validOn(LocalDate day) {
        return TenantContext.currentHome().map(home -> {
            Map<RuleType, RuleSettingsRepository.Row> rows = repository.rowsValidOn(home, day);
            return Arrays.stream(RuleType.values()).map(type -> dto(type, rows.get(type))).toList();
        }).orElse(List.of());
    }

    @Transactional
    public RuleSettingDto change(String typeName, RuleSettingRequest request) {
        UUID home = TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
        RuleType type = Arrays.stream(RuleType.values()).filter(t -> t.name().equals(typeName)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Regel %s gibt es nicht".formatted(typeName)));

        Strength strength = type.kind != RuleType.Kind.RULE ? Strength.HARD : request.strength();
        if (strength == null) {
            throw badRequest("Hart oder weich fehlt");
        }
        if (type == RuleType.LIKES && strength == Strength.HARD) {
            throw badRequest("„Lieber“ ist immer weich (hart wäre „Kann nur“)");
        }
        if (type.plannerOnly() && strength == Strength.HARD) {
            throw badRequest("Diese Regel ist immer weich (nur ein Wunsch für den Planvorschlag)");
        }
        Integer weight = strength == Strength.SOFT ? request.weight() : null;
        if (strength == Strength.SOFT && weight == null) {
            throw badRequest("Eine weiche Regel braucht ein Gewicht (1 bis 5)");
        }
        BigDecimal hours = type.hasHours() ? request.hours() : null;
        if (type.hasHours() && hours == null) {
            throw badRequest("Stunden fehlen");
        }
        if (hours != null && hours.signum() < 0) {
            throw badRequest("Stunden dürfen nicht negativ sein");
        }
        Integer onlyPercent = type.hasPercents() ? request.onlyPercent() : null;
        Integer likesPercent = type.hasPercents() ? request.likesPercent() : null;
        Integer minShifts = type.hasPercents() ? request.minShifts() : null;
        if (type.hasPercents()) {
            List<FieldProblemsException.Problem> problems = new java.util.ArrayList<>();
            if (onlyPercent == null) {
                problems.add(new FieldProblemsException.Problem("onlyPercent", "Prozent für „Kann nur“ fehlt"));
            }
            if (likesPercent == null) {
                problems.add(new FieldProblemsException.Problem("likesPercent", "Prozent für „Lieber“ fehlt"));
            }
            if (onlyPercent != null && likesPercent != null && likesPercent >= onlyPercent) {
                problems.add(new FieldProblemsException.Problem("likesPercent", "„Lieber“ muss unter „Kann nur“ liegen"));
            }
            if (!problems.isEmpty()) {
                throw new FieldProblemsException(problems);
            }
        }
        Integer minFree = type.hasWeekends() ? request.minFreeWeekends() : null;
        Integer minWorked = type.hasWeekends() ? request.minWorkedWeekends() : null;
        if (type.hasWeekends()) {
            checkWeekends(minFree, minWorked);
        }

        Optional<RuleSettingsRepository.Row> latest = repository.latest(home, type);
        if (latest.isPresent() && request.validFrom().isBefore(latest.get().validFrom())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Es gibt schon eine Einstellung ab %s. Gültig ab darf nicht davor liegen.".formatted(latest.get().validFrom()));
        }
        RuleSettingDto before = dto(type, repository.rowsValidOn(home, request.validFrom()).get(type));

        UUID id;
        if (latest.isPresent() && latest.get().validFrom().equals(request.validFrom())) {
            id = latest.get().id();
            repository.update(id, request.active(), strength, weight,
                    new RuleSettingsRepository.Params(hours, onlyPercent, likesPercent, minShifts, minFree, minWorked));
        } else {
            latest.ifPresent(row -> repository.endOn(row.id(), request.validFrom().minusDays(1)));
            id = repository.insert(home, type, request.active(), strength, weight,
                    new RuleSettingsRepository.Params(hours, onlyPercent, likesPercent, minShifts, minFree, minWorked),
                    request.validFrom());
        }

        RuleSettingDto after = dto(type, repository.rowsValidOn(home, request.validFrom()).get(type));
        audit.record("UPDATE", AUDIT_ENTITY, id, before, after);
        return after;
    }

    private static RuleSettingDto dto(RuleType type, RuleSettingsRepository.Row row) {
        boolean rule = type.kind == RuleType.Kind.RULE;
        if (row == null) {
            return new RuleSettingDto(type.name(), type.label, type.kind.name(), true, rule ? type.defaultStrength.name() : null, null,
                    type.defaultHours, type.lawHours, type.hasPercents() ? RuleType.DEFAULT_ONLY_PERCENT : null,
                    type.hasPercents() ? RuleType.DEFAULT_LIKES_PERCENT : null, null,
                    type.hasWeekends() ? RuleType.DEFAULT_MIN_FREE_WEEKENDS : null,
                    type.hasWeekends() ? RuleType.DEFAULT_MIN_WORKED_WEEKENDS : null, null, true, type.hasHours(),
                    type.plannerOnly());
        }
        return new RuleSettingDto(type.name(), type.label, type.kind.name(), row.active(),
                rule ? row.strength().name() : null, rule ? row.weight() : null,
                type.hasHours() ? (row.hours() != null ? row.hours() : type.defaultHours) : null,
                type.lawHours,
                type.hasPercents() ? (row.onlyPercent() != null ? row.onlyPercent() : RuleType.DEFAULT_ONLY_PERCENT) : null,
                type.hasPercents() ? (row.likesPercent() != null ? row.likesPercent() : RuleType.DEFAULT_LIKES_PERCENT) : null,
                type.hasPercents() ? row.minShifts() : null,
                type.hasWeekends() ? minFreeWeekends(row) : null,
                type.hasWeekends() ? minWorkedWeekends(row) : null,
                row.validFrom(), false, type.hasHours(), type.plannerOnly());
    }

    static int minFreeWeekends(RuleSettingsRepository.Row row) {
        return row.minFreeWeekends() != null ? row.minFreeWeekends() : RuleType.DEFAULT_MIN_FREE_WEEKENDS;
    }

    static int minWorkedWeekends(RuleSettingsRepository.Row row) {
        return row.minWorkedWeekends() != null ? row.minWorkedWeekends() : RuleType.DEFAULT_MIN_WORKED_WEEKENDS;
    }

    /** Both numbers are needed (0 = no minimum); together at most 4, as every month has at least 4 weekends. */
    private static void checkWeekends(Integer minFree, Integer minWorked) {
        List<FieldProblemsException.Problem> problems = new java.util.ArrayList<>();
        if (minFree == null) {
            problems.add(new FieldProblemsException.Problem("minFreeWeekends", "Anzahl freie Wochenenden fehlt"));
        }
        if (minWorked == null) {
            problems.add(new FieldProblemsException.Problem("minWorkedWeekends", "Anzahl gearbeitete Wochenenden fehlt"));
        }
        if (minFree != null && minWorked != null && minFree + minWorked > RuleType.MAX_WEEKENDS_TOGETHER) {
            String text = "Frei + gearbeitet zusammen höchstens 4 (jeder Monat hat mindestens 4 Wochenenden)";
            problems.add(new FieldProblemsException.Problem("minFreeWeekends", text));
            problems.add(new FieldProblemsException.Problem("minWorkedWeekends", text));
        }
        if (!problems.isEmpty()) {
            throw new FieldProblemsException(problems);
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
