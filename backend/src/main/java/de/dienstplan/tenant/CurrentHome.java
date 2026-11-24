package de.dienstplan.tenant;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reads the current home through row-level security: no home set means no result. */
@Component
public class CurrentHome {

    public record HomeInfo(UUID id, String name) {
    }

    private final JdbcTemplate jdbc;

    public CurrentHome(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<HomeInfo> get() {
        return jdbc.query("SELECT id, name FROM home WHERE id = current_home_id()",
                        (rs, i) -> new HomeInfo(rs.getObject("id", UUID.class), rs.getString("name")))
                .stream().findFirst();
    }
}
