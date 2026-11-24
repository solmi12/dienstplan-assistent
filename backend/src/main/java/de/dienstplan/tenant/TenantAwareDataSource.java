package de.dienstplan.tenant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Every connection handed out (JPA, JdbcTemplate, ...) first gets the current home:
 * {@code set_config('app.home_id', <home or ''>, false)}. Connections come from a pool and are reused,
 * so the value is overwritten on EVERY checkout; with no home it is '' and RLS shows nothing.
 */
class TenantAwareDataSource extends DelegatingDataSource {

    TenantAwareDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return withCurrentHome(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return withCurrentHome(super.getConnection(username, password));
    }

    private static Connection withCurrentHome(Connection connection) throws SQLException {
        String home = TenantContext.currentHome().map(UUID::toString).orElse("");
        try (PreparedStatement ps = connection.prepareStatement("SELECT set_config('app.home_id', ?, false)")) {
            ps.setString(1, home);
            ps.execute();
            return connection;
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
    }
}
