package de.dienstplan.privacy;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Only the PDL answers data protection requests (she is the one acting for the home, the controller). */
@RestController
class PersonDataController {

    private final PersonDataService service;

    PersonDataController(PersonDataService service) {
        this.service = service;
    }

    /** Download "Datenauskunft-2026-12-11.json"; never stored on the server. */
    @GetMapping("/api/employees/{id}/data-export")
    @PreAuthorize("hasRole('PDL')")
    ResponseEntity<Map<String, Object>> export(@PathVariable UUID id) {
        Map<String, Object> data = service.export(id);
        String file = "Datenauskunft-" + LocalDate.now(PersonDataService.BERLIN) + ".json";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(data);
    }
}
