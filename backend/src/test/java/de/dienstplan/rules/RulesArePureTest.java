package de.dienstplan.rules;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/** CLAUDE.md: the rules module has NO database or web code, so it can be tested alone. */
class RulesArePureTest {

    @Test
    void rulesUseNoFrameworkDatabaseOrWebCode() {
        JavaClasses rules = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("de.dienstplan.rules");

        noClasses().should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "jakarta.servlet..", "org.hibernate..",
                        "java.sql..", "javax.sql..", "tools.jackson..", "com.fasterxml..",
                        "de.dienstplan.tenant..", "de.dienstplan.shiftcodes..", "de.dienstplan.auth..")
                .because("the rule check must stay pure Java, testable without database or web")
                .check(rules);
    }
}
