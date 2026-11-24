package de.dienstplan;

import org.springframework.boot.SpringApplication;

public class TestDienstplanBackendApplication {

	public static void main(String[] args) {
		SpringApplication.from(DienstplanBackendApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
