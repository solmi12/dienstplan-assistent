package de.dienstplan.buildings;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.dienstplan.tenant.TenantContext;

/** Buildings of the current home, for PDL and WBL. Row-level security keeps other homes out as well. */
@RestController
@RequestMapping("/api/buildings")
class BuildingController {

    /** @param code short code as on the plan, e.g. AB */
    record BuildingDto(UUID id, String code, String name) {
    }

    private final JdbcTemplate jdbc;

    BuildingController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Sorted by code. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PDL', 'WBL')")
    @Transactional(readOnly = true)
    List<BuildingDto> buildings() {
        return TenantContext.currentHome()
                .map(home -> jdbc.query("SELECT id, code, name FROM building WHERE home_id = ? ORDER BY code",
                        (rs, n) -> new BuildingDto(rs.getObject("id", UUID.class), rs.getString("code"),
                                rs.getString("name")), home))
                .orElse(List.of());
    }
}
