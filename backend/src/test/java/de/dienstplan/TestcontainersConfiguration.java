package de.dienstplan;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Throwaway PostgreSQL 16 for tests, set up like production:
 * Flyway migrates as the container's superuser (the table owner), the application connects as the
 * row-level-security app user {@link #APP_DB_USER} that Flyway V2 creates. Test setup across homes
 * uses {@link AdminDb}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	public static final String APP_DB_USER = "dienstplan_app";
	public static final String APP_DB_PASSWORD = "test-app-password";

	@Bean
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:16"));
	}

	@Bean
	DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
		return registry -> {
			registry.add("spring.datasource.url", postgres::getJdbcUrl);
			registry.add("spring.datasource.username", () -> APP_DB_USER);
			registry.add("spring.datasource.password", () -> APP_DB_PASSWORD);
			registry.add("spring.flyway.url", postgres::getJdbcUrl);
			registry.add("spring.flyway.user", postgres::getUsername);
			registry.add("spring.flyway.password", postgres::getPassword);
			registry.add("spring.flyway.placeholders.app_db_user", () -> APP_DB_USER);
			registry.add("spring.flyway.placeholders.app_db_password", () -> APP_DB_PASSWORD);
		};
	}

	@Bean
	AdminDb adminDb(PostgreSQLContainer postgres) {
		var dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
		return new AdminDb(new JdbcTemplate(dataSource), new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
	}

}
