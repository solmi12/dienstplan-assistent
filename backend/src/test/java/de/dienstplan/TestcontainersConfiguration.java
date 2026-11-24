package de.dienstplan;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Throwaway PostgreSQL 16 for tests. The container's user is a superuser: it runs Flyway and is the
 * test datasource (handy for setting up rows of several homes). Flyway script V2 creates the
 * row-level-security app user {@link #APP_DB_USER} with {@link #APP_DB_PASSWORD}.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	static final String APP_DB_USER = "dienstplan_app";
	static final String APP_DB_PASSWORD = "test-app-password";

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:16"));
	}

	@Bean
	DynamicPropertyRegistrar flywayProperties(PostgreSQLContainer postgres) {
		return registry -> {
			registry.add("spring.flyway.url", postgres::getJdbcUrl);
			registry.add("spring.flyway.user", postgres::getUsername);
			registry.add("spring.flyway.password", postgres::getPassword);
			registry.add("spring.flyway.placeholders.app_db_user", () -> APP_DB_USER);
			registry.add("spring.flyway.placeholders.app_db_password", () -> APP_DB_PASSWORD);
		};
	}

}
