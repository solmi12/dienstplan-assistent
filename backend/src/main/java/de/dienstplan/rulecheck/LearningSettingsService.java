package de.dienstplan.rulecheck;

import java.time.LocalDate;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads PREFERENCE_LEARNING for other modules (the import learns "kann nur" / "lieber" with it). */
@Service
public class LearningSettingsService {

    private final RuleSettingsRepository repository;

    LearningSettingsService(RuleSettingsRepository repository) {
        this.repository = repository;
    }

    /** The setting valid on {@code day}; defaults (on, 80 %, 70 %, no minimum) without a saved row. */
    @Transactional(readOnly = true)
    public LearningSettings validOn(UUID home, LocalDate day) {
        RuleSettingsRepository.Row row = repository.rowsValidOn(home, day).get(RuleType.PREFERENCE_LEARNING);
        if (row == null) {
            return new LearningSettings(true, RuleType.DEFAULT_ONLY_PERCENT, RuleType.DEFAULT_LIKES_PERCENT, null);
        }
        return new LearningSettings(row.active(),
                row.onlyPercent() != null ? row.onlyPercent() : RuleType.DEFAULT_ONLY_PERCENT,
                row.likesPercent() != null ? row.likesPercent() : RuleType.DEFAULT_LIKES_PERCENT,
                row.minShifts());
    }
}
