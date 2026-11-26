package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import de.dienstplan.audit.AuditLog;
import de.dienstplan.rules.Strength;
import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

/**
 * Rules the PDL adds from templates. A change applies from a date on (a new version; the one before
 * ends the day before), so old plans keep their rules. Removing = ending the rule on a last day.
 * Every change is written to the audit log.
 */
@Service
class TemplateRuleService {

    static final String AUDIT_ENTITY = "template_rule";

    private final TemplateRuleRepository repository;
    private final JdbcTemplate jdbc;
    private final AuditLog audit;

    TemplateRuleService(TemplateRuleRepository repository, JdbcTemplate jdbc, AuditLog audit) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    List<TemplateRuleDtos.TemplateDto> templates() {
        return Arrays.stream(RuleTemplate.values()).map(t -> new TemplateRuleDtos.TemplateDto(t.name(), t.label,
                t.param.name(), t.countLabel, t.param == RuleTemplate.Param.COUNT ? t.minCount : null,
                t.suggestedCount, t.suggestedStrength == null ? null : t.suggestedStrength.name())).toList();
    }

    @Transactional(readOnly = true)
    public List<TemplateRuleDtos.RuleDto> validOn(LocalDate day) {
        return TenantContext.currentHome()
                .map(home -> repository.validOn(home, day).stream().map(TemplateRuleService::dto).toList())
                .orElse(List.of());
    }

    @Transactional
    public TemplateRuleDtos.RuleDto create(TemplateRuleDtos.RuleRequest request) {
        UUID home = home();
        check(home, request);
        UUID seriesId = UUID.randomUUID();
        repository.insert(home, seriesId, request);
        TemplateRuleDtos.RuleDto after = current(home, seriesId, request.validFrom());
        audit.record("CREATE", AUDIT_ENTITY, seriesId, null, after);
        return after;
    }

    /** A new version from {@code validFrom}; the same date changes that version. */
    @Transactional
    public TemplateRuleDtos.RuleDto change(UUID seriesId, TemplateRuleDtos.RuleRequest request) {
        UUID home = home();
        TemplateRuleRepository.Row latest = latest(home, seriesId);
        if (latest.template() != request.template()) {
            throw new FieldProblemException("template", "Die Vorlage einer Regel kann nicht geändert werden");
        }
        check(home, request);
        if (request.validFrom().isBefore(latest.validFrom())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Es gibt schon eine Änderung ab %s. Gültig ab darf nicht davor liegen.".formatted(german(latest.validFrom())));
        }
        TemplateRuleDtos.RuleDto before = repository.versionOn(home, seriesId, request.validFrom())
                .map(TemplateRuleService::dto).orElse(null);
        if (latest.validFrom().equals(request.validFrom())) {
            repository.update(latest.id(), request);
        } else {
            if (latest.validTo() == null || !latest.validTo().isBefore(request.validFrom())) {
                repository.endOn(latest.id(), request.validFrom().minusDays(1));
            }
            repository.insert(home, seriesId, request);
        }
        TemplateRuleDtos.RuleDto after = current(home, seriesId, request.validFrom());
        audit.record("UPDATE", AUDIT_ENTITY, seriesId, before, after);
        return after;
    }

    /** The rule applies until {@code lastDay}, then no more. */
    @Transactional
    public TemplateRuleDtos.RuleDto end(UUID seriesId, LocalDate lastDay) {
        UUID home = home();
        TemplateRuleRepository.Row latest = latest(home, seriesId);
        if (lastDay.isBefore(latest.validFrom())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Letzter Tag darf nicht vor dem Beginn (%s) liegen".formatted(german(latest.validFrom())));
        }
        TemplateRuleDtos.RuleDto before = dto(latest);
        repository.endOn(latest.id(), lastDay);
        TemplateRuleDtos.RuleDto after = dto(latest(home, seriesId));
        audit.record("END", AUDIT_ENTITY, seriesId, before, after);
        return after;
    }

    // ---- checks ----

    private void check(UUID home, TemplateRuleDtos.RuleRequest r) {
        if (r.employeeId() != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM employee WHERE home_id = ? AND id = ?)", Boolean.class, home, r.employeeId()))) {
            throw new FieldProblemException("employeeId", "Mitarbeiter nicht gefunden");
        }
        switch (r.template().param) {
            case COUNT -> {
                if (r.count() == null) {
                    throw new FieldProblemException("count", "Zahl fehlt (%s)".formatted(r.template().countLabel));
                }
                if (r.count() < r.template().minCount) {
                    throw new FieldProblemException("count", "Zahl: mindestens %d".formatted(r.template().minCount));
                }
            }
            case WEEKDAYS -> {
                if (r.weekdays() == null || r.weekdays().isEmpty() || r.weekdays().contains(null)) {
                    throw new FieldProblemException("weekdays", "Mindestens einen Wochentag wählen");
                }
            }
            case SHIFTS -> {
                if (r.after() == null) {
                    throw new FieldProblemException("after", "Erster Dienst fehlt");
                }
                if (r.next() == null) {
                    throw new FieldProblemException("next", "Dienst am nächsten Tag fehlt");
                }
            }
        }
        if (r.strength() == Strength.SOFT && r.weight() == null) {
            throw new FieldProblemException("weight", "Eine weiche Regel braucht ein Gewicht (1 bis 5)");
        }
    }

    // ---- helpers ----

    private TemplateRuleRepository.Row latest(UUID home, UUID seriesId) {
        return repository.latest(home, seriesId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Regel nicht gefunden"));
    }

    private TemplateRuleDtos.RuleDto current(UUID home, UUID seriesId, LocalDate day) {
        Optional<TemplateRuleRepository.Row> row = repository.versionOn(home, seriesId, day);
        return dto(row.orElseGet(() -> latest(home, seriesId)));
    }

    private static TemplateRuleDtos.RuleDto dto(TemplateRuleRepository.Row row) {
        return new TemplateRuleDtos.RuleDto(row.seriesId(), row.template().name(), row.template().label,
                row.employeeId(), row.count(), row.weekdays(), row.after(), row.next(), row.strength().name(),
                row.weight(), row.validFrom(), row.validTo());
    }

    private static String german(LocalDate date) {
        return "%02d.%02d.%d".formatted(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }
}
