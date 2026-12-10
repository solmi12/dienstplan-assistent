package de.dienstplan.balance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.YearMonth;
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
 * /api/soll-formula on a real PostgreSQL. Invented home: Anna 38,50 Std./Woche and Mini 104,00 Std./Jahr, months
 * January to March 2027 imported with Soll values made by the formulas (TEST VALUES).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class SollFormulaApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009f1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009f2");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Soll Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL')", homeA, PDL_A, homeA, WBL_A);
        UUID anna = person("Test, Anna", "38,50 Std./Woche", "38.50", "WOCHE");
        UUID mini = person("Test, Mini", "104,00 Std./Jahr", "104.00", "JAHR");
        for (int m = 1; m <= 3; m++) {
            YearMonth month = YearMonth.of(2027, m);
            balance(anna, month, SollFormula.WEEKDAYS.soll(new BigDecimal("38.50"), month));
            balance(mini, month, new BigDecimal("8.00"));
        }
    }

    private UUID person(String name, String contract, String hours, String period) {
        UUID id = db.queryForObject("INSERT INTO employee (home_id, name, staff_group) VALUES (?, ?, 'FACHKRAFT') RETURNING id",
                UUID.class, homeA, name);
        db.update("INSERT INTO contract (home_id, employee_id, name, hours, period, valid_from) VALUES (?, ?, ?, ?::numeric, ?, DATE '2020-01-01')",
                homeA, id, contract, hours, period);
        return id;
    }

    private void balance(UUID employee, YearMonth month, BigDecimal soll) {
        db.update("""
                INSERT INTO month_balance (home_id, employee_id, month, soll_hours, saldo_vm, ist_hours, saldo)
                VALUES (?, ?, ?, ?, 0, 0, 0)""", homeA, employee, month.atDay(1), soll);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "soll_formula", "month_balance", "contract", "employee", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void theImportsSuggestTheFormulaPerPeriod() throws Exception {
        mvc.perform(as(WBL_A, "WBL", get("/api/soll-formula/suggestion")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months[0]").value("2027-01"))
                .andExpect(jsonPath("$.months[2]").value("2027-03"))
                .andExpect(jsonPath("$.week.observations").value(3))
                .andExpect(jsonPath("$.week.recommended").value("WEEKDAYS"))
                .andExpect(jsonPath("$.week.candidates[0].label").value("Wochenstunden ÷ 5 × Werktage Mo–Fr des Monats"))
                .andExpect(jsonPath("$.week.candidates[0].matched").value(3))
                .andExpect(jsonPath("$.week.mismatches").isEmpty())
                .andExpect(jsonPath("$.year.recommended").value("YEAR_FOUR_WEEKS"));
    }

    @Test
    void thePdlConfirmsAFormulaFromADate() throws Exception {
        mvc.perform(as(PDL_A, "PDL", get("/api/soll-formula?date=2027-04-15")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.week").isEmpty());

        set("WOCHE", "{\"formula\":\"WEEKDAYS\",\"validFrom\":\"2027-04-01\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formula").value("WEEKDAYS"))
                .andExpect(jsonPath("$.validFrom").value("2027-04-01"));
        mvc.perform(as(PDL_A, "PDL", get("/api/soll-formula?date=2027-04-15")))
                .andExpect(jsonPath("$.week.formula").value("WEEKDAYS"))
                .andExpect(jsonPath("$.year").isEmpty());
        mvc.perform(as(PDL_A, "PDL", get("/api/soll-formula?date=2027-03-31"))).andExpect(jsonPath("$.week").isEmpty());

        // a later change ends the first one the day before
        set("WOCHE", "{\"formula\":\"CALENDAR_DAYS\",\"validFrom\":\"2027-07-01\"}").andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT valid_to FROM soll_formula WHERE home_id = ? AND formula = 'WEEKDAYS'",
                java.time.LocalDate.class, homeA)).isEqualTo("2027-06-30");
        set("WOCHE", "{\"formula\":\"WEEKDAYS\",\"validFrom\":\"2027-05-01\"}").andExpect(status().isConflict());
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND entity = 'soll_formula'", Integer.class, homeA))
                .isEqualTo(2);
    }

    @Test
    void wrongInputAndRoles() throws Exception {
        set("WOCHE", "{\"formula\":\"YEAR_TWELFTH\",\"validFrom\":\"2027-04-01\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("formula"))
                .andExpect(jsonPath("$.detail").value("Diese Formel gilt für Verträge mit Std./Jahr, nicht Std./Woche"));
        set("WOCHE", "{\"formula\":\"RATEN\",\"validFrom\":\"2027-04-01\"}").andExpect(status().isBadRequest());
        set("WOCHE", "{\"formula\":\"WEEKDAYS\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("validFrom"));
        set("MONAT", "{\"formula\":\"WEEKDAYS\",\"validFrom\":\"2027-04-01\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("period"));
        mvc.perform(as(WBL_A, "WBL", put("/api/soll-formula/WOCHE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"formula\":\"WEEKDAYS\",\"validFrom\":\"2027-04-01\"}"))).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions set(String period, String body) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", put("/api/soll-formula/" + period).contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
