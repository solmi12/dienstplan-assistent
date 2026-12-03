package de.dienstplan.employees;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Employee API on a real PostgreSQL, app connected as the row-level-security user.
 * People, homes and contract hours are invented test data.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class EmployeeApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000000a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000000a2");
    static final UUID MITARBEITER_A = UUID.fromString("e0000000-0000-4000-8000-0000000000a3");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000000b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;
    UUID buildingA;
    UUID buildingB;
    UUID anna;
    UUID fremdOfB;

    @BeforeEach
    void twoHomes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Personal Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Personal Haus B') RETURNING id", UUID.class);
        db.update("""
                INSERT INTO app_user (home_id, keycloak_id, role)
                VALUES (?, ?, 'PDL'), (?, ?, 'WBL'), (?, ?, 'MITARBEITER'), (?, ?, 'PDL')""",
                homeA, PDL_A, homeA, WBL_A, homeA, MITARBEITER_A, homeB, PDL_B);
        buildingA = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'A', 'Testbau A') RETURNING id",
                UUID.class, homeA);
        buildingB = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'B', 'Testbau B') RETURNING id",
                UUID.class, homeB);
        anna = db.queryForObject("""
                INSERT INTO employee (home_id, name, title, staff_group) VALUES (?, 'Anders, Anna', 'Pflegefachkraft', 'FACHKRAFT')
                RETURNING id""", UUID.class, homeA);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, 'Vollzeit', 40.00, 'WOCHE', DATE '2020-01-01')",
                homeA, anna);
        fremdOfB = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Fremd, Fritz', 'HELFER') RETURNING id",
                UUID.class, homeB);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "contract", "employee_building", "employee", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    // ---- reading ----

    @Test
    void listShowsOnlyTheOwnHomesEmployeesWithGroupAndContractAsWritten() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/employees")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Anders, Anna")))
                .andExpect(jsonPath("$[0].title").value("Pflegefachkraft"))
                .andExpect(jsonPath("$[0].group").value("FACHKRAFT"))
                .andExpect(jsonPath("$[0].contract.name").value("Vollzeit"))
                .andExpect(jsonPath("$[0].contract.hours").value("40.00"))
                .andExpect(jsonPath("$[0].contract.period").value("WOCHE"))
                .andExpect(jsonPath("$[0].needsSetup").value(false));
    }

    @Test
    void wblMayReadButMitarbeiterMayNot() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/employees"))).andExpect(status().isOk());
        mvc.perform(as(MITARBEITER_A, "MITARBEITER", get("/api/employees"))).andExpect(status().isForbidden());
    }

    // ---- creating ----

    @Test
    void pdlAddsPersonWithFreeTitleGroupAndYearlyContract() throws Exception {
        String body = """
                {"name":"Berger, Bea","title":"Krankenschwester/Krankenpfleger","group":"FACHKRAFT",
                 "homeBuildingId":"%s","activeFrom":"2026-01-01",
                 "contract":{"name":"Minijob","hours":"104.00","period":"JAHR","validFrom":"2026-12-01"}}"""
                .formatted(buildingA);

        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Krankenschwester/Krankenpfleger"))
                .andExpect(jsonPath("$.group").value("FACHKRAFT"))
                .andExpect(jsonPath("$.homeBuildingId").value(buildingA.toString()))
                .andExpect(jsonPath("$.contract.hours").value("104.00"))
                .andExpect(jsonPath("$.contract.period").value("JAHR"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.activeFrom").value("2026-01-01"))
                .andExpect(jsonPath("$.activeUntil").doesNotExist());

        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'CREATE' AND entity = 'employee'", homeA))
                .isEqualTo(1);
    }

    @Test
    void personWithoutGroupAndContractIsSavedWithWarning() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Neu, Nora\",\"title\":\"irgendein Titel\",\"activeFrom\":\"2026-01-01\"}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.group").doesNotExist())
                .andExpect(jsonPath("$.missingSetup", contains("GROUP", "CONTRACT")))
                .andExpect(jsonPath("$.needsSetup").value(true));
    }

    @Test
    void rejectsMissingNameUnknownGroupAndBadHoursWithReadableMessages() throws Exception {
        post400("{\"title\":\"ohne Namen\"}", "Name fehlt");
        post400("{\"name\":\"X, Y\",\"group\":\"ARZT\"}",
                "group: ungültiger Wert \"ARZT\". Erlaubt: FACHKRAFT, HELFER, AZUBI, VERWALTUNG, SONSTIGE");
        post400("""
                {"name":"X, Y","contract":{"name":"Vollzeit","hours":"40,00","period":"WOCHE","validFrom":"2026-12-01"}}""",
                "Stunden wie geschrieben, z. B. 40.00");
        post400("""
                {"name":"X, Y","contract":{"name":"Vollzeit","hours":"0","period":"WOCHE","validFrom":"2026-12-01"}}""",
                "größer als 0");
        post400("""
                {"name":"X, Y","contract":{"name":"Vollzeit","hours":"40.00","period":"MONAT","validFrom":"2026-12-01"}}""",
                "contract.period: ungültiger Wert \"MONAT\". Erlaubt: WOCHE, JAHR");
        post400("""
                {"name":"X, Y","contract":{"name":"Vollzeit","hours":"40.00","period":"WOCHE","validFrom":"2026-13-01"}}""",
                "contract.validFrom: ungültiger Wert");
        post400("{\"name\":", "kein gültiges JSON");
    }

    @Test
    void everyInvalidFieldIsListedForTheForm() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":" ","contract":{"name":"","hours":"40,00","period":"WOCHE","validFrom":"2026-12-01"}}""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", contains("contract.hours", "contract.name", "name")))
                .andExpect(jsonPath("$.errors[*].message",
                        contains("Stunden wie geschrieben, z. B. 40.00", "Vertragsname fehlt", "Name fehlt")))
                .andExpect(jsonPath("$.detail").value("Stunden wie geschrieben, z. B. 40.00; Vertragsname fehlt; Name fehlt"));
    }

    @Test
    void rejectsBuildingOfAnotherHome() throws Exception {
        post400("{\"name\":\"X, Y\",\"homeBuildingId\":\"%s\"}".formatted(buildingB), "Station nicht gefunden");
    }

    @Test
    void onlyPdlMayChange() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X, Y\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", post("/api/employees/" + anna + "/deactivate")))
                .andExpect(status().isForbidden());
    }

    // ---- changing ----

    @Test
    void pdlChangesTitleAndGroup() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"title\":\"Verwaltung\",\"group\":\"VERWALTUNG\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Verwaltung"))
                .andExpect(jsonPath("$.group").value("VERWALTUNG"))
                .andExpect(jsonPath("$.contract.hours").value("40.00"));
    }

    // ---- other stations ("also works in") ----

    @Test
    void pdlSetsOtherStationsAndTheHomeStationIsNotRepeated() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"homeBuildingId\":\"%s\",\"otherBuildingIds\":[\"%s\",\"%s\"]}"
                                .formatted(buildingA, neubau, buildingA))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.homeBuildingId").value(buildingA.toString()))
                .andExpect(jsonPath("$.otherBuildingIds", contains(neubau.toString())));
        mvc.perform(as(PDL_A, "PDL", get("/api/employees")))
                .andExpect(jsonPath("$[0].otherBuildingIds", contains(neubau.toString())));
    }

    @Test
    void editWithoutOtherStationsKeepsThemAndEmptyListRemovesThem() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO employee_building (home_id, employee_id, building_id) VALUES (?, ?, ?)", homeA, anna, neubau);
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"group\":\"FACHKRAFT\"}")))
                .andExpect(jsonPath("$.otherBuildingIds", contains(neubau.toString())));
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"otherBuildingIds\":[]}")))
                .andExpect(jsonPath("$.otherBuildingIds", hasSize(0)));
    }

    @Test
    void newPersonWithOtherStations() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Beide, Berta\",\"group\":\"HELFER\",\"activeFrom\":\"2026-01-01\",\"homeBuildingId\":\"%s\",\"otherBuildingIds\":[\"%s\"]}"
                                .formatted(buildingA, neubau))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.otherBuildingIds", contains(neubau.toString())));
    }

    @Test
    void otherStationOfAnotherHomeIsRejected() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"otherBuildingIds\":[\"%s\"]}".formatted(buildingB))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Station nicht gefunden"))
                .andExpect(jsonPath("$.errors[0].field").value("otherBuildingIds[0]"));
    }

    @Test
    void contractIsNotChangedByEdit() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":"Anders, Anna","contract":{"name":"Teilzeit","hours":"20.00","period":"WOCHE","validFrom":"2026-12-01"}}""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("Neuer Vertrag")));
    }

    @Test
    void newContractEndsThePreviousOneTheDayBefore() throws Exception {
        LocalDate from = LocalDate.now().minusDays(10);
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/" + anna + "/contracts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Teilzeit\",\"hours\":\"27.00\",\"period\":\"WOCHE\",\"validFrom\":\"%s\"}".formatted(from))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contract.name").value("Teilzeit"))
                .andExpect(jsonPath("$.contract.hours").value("27.00"));

        assertThat(db.queryForObject("SELECT valid_to FROM contract WHERE employee_id = ? AND name = 'Vollzeit'",
                LocalDate.class, anna)).isEqualTo(from.minusDays(1));
        assertThat(count("SELECT count(*) FROM contract WHERE employee_id = ?", anna)).as("history kept").isEqualTo(2);
    }

    @Test
    void newContractMustStartAfterThePreviousOne() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/" + anna + "/contracts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Teilzeit\",\"hours\":\"27.00\",\"period\":\"WOCHE\",\"validFrom\":\"2020-01-01\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("2020-01-01")));
    }

    @Test
    void deactivateMeansAktivBisTodayAndActivateOpensTheEnd() throws Exception {
        String today = LocalDate.now().toString();
        // user decision 2026-11-30: Deaktivieren = Aktiv bis today, so today is still the last active day
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/" + anna + "/deactivate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeUntil").value(today))
                .andExpect(jsonPath("$.active").value(true));
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'DEACTIVATE'", homeA)).isEqualTo(1);

        mvc.perform(as(PDL_A, "PDL", post("/api/employees/" + anna + "/activate")))
                .andExpect(jsonPath("$.activeUntil").doesNotExist())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void personWhoLeftIsHiddenUnlessAskedAndFutureStartersAreListed() throws Exception {
        db.update("UPDATE employee SET active_until = ? WHERE id = ?", LocalDate.now().minusDays(1), anna);
        mvc.perform(as(PDL_A, "PDL", get("/api/employees"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(PDL_A, "PDL", get("/api/employees?includeInactive=true")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].active").value(false));

        db.update("UPDATE employee SET active_from = ?, active_until = NULL WHERE id = ?", LocalDate.now().plusMonths(1), anna);
        mvc.perform(as(PDL_A, "PDL", get("/api/employees")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].active").value(false));
        // not started yet: Deaktivieren would end before the start
        mvc.perform(as(PDL_A, "PDL", post("/api/employees/" + anna + "/deactivate")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("Beginnt erst am")));
    }

    @Test
    void pdlSetsOnlyTheHomeStation() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        db.update("INSERT INTO employee_building (home_id, employee_id, building_id) VALUES (?, ?, ?)", homeA, anna, neubau);

        // Neubau becomes the home station: no longer listed under "also works in"; name, group, contract stay
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/home-station").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buildingId\":\"%s\"}".formatted(neubau))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.homeBuildingId").value(neubau.toString()))
                .andExpect(jsonPath("$.otherBuildingIds", hasSize(0)))
                .andExpect(jsonPath("$.name").value("Anders, Anna"))
                .andExpect(jsonPath("$.contract.hours").value("40.00"));
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'HOME_STATION'", homeA)).isEqualTo(1);

        // null = no home station
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/home-station").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buildingId\":null}")))
                .andExpect(jsonPath("$.homeBuildingId").doesNotExist());

        // other home's station, deactivated station, WBL
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/home-station").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buildingId\":\"%s\"}".formatted(buildingB))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("buildingId"))
                .andExpect(jsonPath("$.errors[0].message").value("Station nicht gefunden"));
        db.update("UPDATE building SET active = false WHERE id = ?", neubau);
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/home-station").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buildingId\":\"%s\"}".formatted(neubau))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Station ist deaktiviert"));
        mvc.perform(as(WBL_A, "WBL", put("/api/employees/" + anna + "/home-station").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"buildingId\":null}")))
                .andExpect(status().isForbidden());
    }

    @Test
    void pdlSetsBothDatesAndTheyMustFit() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/active-dates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activeFrom\":\"2026-04-01\",\"activeUntil\":\"2027-03-31\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeFrom").value("2026-04-01"))
                .andExpect(jsonPath("$.activeUntil").value("2027-03-31"));
        assertThat(count("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'ACTIVE_DATES'", homeA)).isEqualTo(1);

        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/active-dates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activeFrom\":\"2026-04-01\",\"activeUntil\":\"2026-03-31\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("activeUntil"))
                .andExpect(jsonPath("$.errors[0].message").value("Aktiv bis darf nicht vor Aktiv ab liegen"));
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna + "/active-dates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activeUntil\":\"2026-03-31\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("activeFrom"));
        mvc.perform(as(WBL_A, "WBL", put("/api/employees/" + anna + "/active-dates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"activeFrom\":\"2026-04-01\"}")))
                .andExpect(status().isForbidden());
        // editing the person does not touch the dates
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + anna).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Anders, Anna\",\"activeFrom\":\"2020-01-01\"}")))
                .andExpect(jsonPath("$.activeFrom").value("2026-04-01"));
    }

    @Test
    void createNeedsAktivAbAndFittingDates() throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X, Y\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("activeFrom"))
                .andExpect(jsonPath("$.errors[0].message").value("Aktiv ab fehlt"));
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X, Y\",\"activeFrom\":\"2027-01-01\",\"activeUntil\":\"2026-12-31\"}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("activeUntil"));
        // starting next month is fine
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Neu, Nele\",\"activeFrom\":\"%s\"}".formatted(LocalDate.now().plusMonths(1)))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void employeesOfAMonthAreThoseActiveOnAtLeastOneDay() throws Exception {
        db.update("UPDATE employee SET active_from = DATE '2027-01-01', active_until = DATE '2027-03-15' WHERE id = ?", anna);
        mvc.perform(as(PDL_A, "PDL", get("/api/employees?month=2026-12"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(PDL_A, "PDL", get("/api/employees?month=2027-01"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(as(PDL_A, "PDL", get("/api/employees?month=2027-03"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(as(PDL_A, "PDL", get("/api/employees?month=2027-04"))).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void otherHomesEmployeeIsNotFound() throws Exception {
        mvc.perform(as(PDL_A, "PDL", put("/api/employees/" + fremdOfB).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Gehackt\"}")))
                .andExpect(status().isNotFound());
        assertThat(db.queryForObject("SELECT name FROM employee WHERE id = ?", String.class, fremdOfB))
                .isEqualTo("Fremd, Fritz");
    }

    // ---- helpers ----

    private void post400(String body, String detailPart) throws Exception {
        mvc.perform(as(PDL_A, "PDL", post("/api/employees").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString(detailPart)));
    }

    private long count(String sql, Object... args) {
        return db.queryForObject(sql, Long.class, args);
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
