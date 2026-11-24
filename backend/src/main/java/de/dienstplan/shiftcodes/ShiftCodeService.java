package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import de.dienstplan.tenant.TenantContext;

/** Public API of the module: the legend of the current home. */
@Service
public class ShiftCodeService {

    private static final Comparator<ShiftCode> LEGEND_ORDER = Comparator
            .comparing(ShiftCode::getCategory)
            .thenComparing(ShiftCode::getStartTime, Comparator.nullsLast(Comparator.<LocalTime>naturalOrder()))
            .thenComparing(ShiftCode::getCode);

    private final ShiftCodeRepository repository;

    ShiftCodeService(ShiftCodeRepository repository) {
        this.repository = repository;
    }

    /** Codes of the current home valid on the given day, in legend order. Empty if the user has no home. */
    @Transactional(readOnly = true)
    public List<ShiftCodeDto> validOn(LocalDate day) {
        return TenantContext.currentHome()
                .map(home -> repository.findValidOn(home, day).stream()
                        .sorted(LEGEND_ORDER)
                        .map(ShiftCodeDto::of)
                        .toList())
                .orElse(List.of());
    }
}
