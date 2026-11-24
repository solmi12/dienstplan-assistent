package de.dienstplan;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Spring Modulith: every direct sub-package (auth, tenant, shiftcodes, ...) is a module. A module may
 * only use the public types in another module's top-level package, and there must be no cycles.
 */
class ModularityTest {

    @Test
    void modulesOnlyUseEachOthersPublicApi() {
        ApplicationModules.of(DienstplanBackendApplication.class).verify();
    }
}
