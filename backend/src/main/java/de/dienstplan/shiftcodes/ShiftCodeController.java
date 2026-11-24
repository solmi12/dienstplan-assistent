package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShiftCodeController {

    private final ShiftCodeService service;

    ShiftCodeController(ShiftCodeService service) {
        this.service = service;
    }

    /** The legend of the logged-in user's home, valid on {@code date} (default: today). */
    @GetMapping("/api/shift-codes")
    List<ShiftCodeDto> shiftCodes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.validOn(date != null ? date : LocalDate.now());
    }
}
