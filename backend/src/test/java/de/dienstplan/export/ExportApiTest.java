package de.dienstplan.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.UUID;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * GET /api/schedules/{month}/export on a real PostgreSQL. Invented home: Anna (Fachkraft) with F6 on 01.03.2027 in
 * the plan and on 02.03. in suggestion 1. TEST VALUES.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ExportApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009e1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009e2");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID anna;
    UUID f6;
    UUID altbau;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Export Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL')", homeA, PDL_A, homeA, WBL_A);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        anna = db.queryForObject("""
                INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, 'Test, Anna', 'FACHKRAFT', ?)
                RETURNING id""", UUID.class, homeA, altbau);
        f6 = db.queryForObject("""
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, 'F6', 'Frühdienst', 'FRUEH', 'MAIN', '06:15', '13:45', 7.00, true, false, false, true, DATE '2000-01-01')
                RETURNING id""", UUID.class, homeA);
        UUID march = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-03-01', 'PLANNING') RETURNING id",
                UUID.class, homeA);
        entry(march, "2027-03-01", "MANUAL");
    }

    private void entry(UUID schedule, String day, String source) {
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, ?::date, ?, ?, false, ?)""", homeA, schedule, anna, day, f6, altbau, source);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "assignment", "schedule", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void thePlanAsExcelDownload() throws Exception {
        byte[] file = export(PDL_A, "PDL", "/api/schedules/2027-03/export?format=xlsx")
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Dienstplan-2027-03.xlsx\""))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();

        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            Sheet s = wb.getSheet(ExcelWriter.SHEET);
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Dienstplan März 2027");
            assertThat(s.getRow(1).getCell(0).getStringCellValue()).startsWith("Export Haus A · erstellt am ");
            var row = s.getRow(ExcelWriter.FIRST_PERSON);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("Test, Anna");
            assertThat(row.getCell(ExcelWriter.FIRST_DAY).getStringCellValue()).isEqualTo("F6");
            assertThat(row.getCell(ExcelWriter.FIRST_DAY + 1).getStringCellValue()).isEmpty();
        }
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'EXPORT'", Integer.class, homeA))
                .isEqualTo(1);
    }

    @Test
    void aSuggestionAsPdfAlsoForTheWbl() throws Exception {
        export(WBL_A, "WBL", "/api/schedules/2027-03/export?format=pdf&variant=1").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für März 2027 gibt es keinen Vorschlag 1"));

        UUID suggestion = db.queryForObject("""
                INSERT INTO schedule (home_id, month, variant, status) VALUES (?, DATE '2027-03-01', 1, 'SUGGESTION') RETURNING id""",
                UUID.class, homeA);
        entry(suggestion, "2027-03-01", "MANUAL");
        entry(suggestion, "2027-03-02", "SOLVER");

        byte[] file = export(WBL_A, "WBL", "/api/schedules/2027-03/export?format=pdf&variant=1")
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Dienstplan-2027-03-Vorschlag-1.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (PdfReader reader = new PdfReader(file)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            // two F6 in the suggestion: Ist 14,00
            assertThat(text).contains("Dienstplan März 2027 – Vorschlag 1", "Test, Anna", "14,00", "Frühdienst");
        }
    }

    @Test
    void onlyThePeopleOfOneStation() throws Exception {
        UUID neubau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'NB', 'Neubau') RETURNING id",
                UUID.class, homeA);
        byte[] file = export(PDL_A, "PDL", "/api/schedules/2027-03/export?format=xlsx&station=" + altbau)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Dienstplan-2027-03-AB.xlsx\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            Sheet s = wb.getSheet(ExcelWriter.SHEET);
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Dienstplan März 2027 – Station Altbau (AB)");
            assertThat(s.getRow(ExcelWriter.FIRST_PERSON).getCell(0).getStringCellValue()).isEqualTo("Test, Anna");
        }
        // Anna (home station AB, entry on AB) is not on the Neubau sheet
        file = export(PDL_A, "PDL", "/api/schedules/2027-03/export?format=pdf&station=" + neubau)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"Dienstplan-2027-03-NB.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (PdfReader reader = new PdfReader(file)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Station Neubau (NB)").doesNotContain("Test, Anna");
        }
        assertThat(db.queryForObject(
                "SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'EXPORT' AND after ->> 'station' = 'AB'",
                Integer.class, homeA)).isEqualTo(1);

        export(PDL_A, "PDL", "/api/schedules/2027-03/export?station=xyz").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("station"));
        export(PDL_A, "PDL", "/api/schedules/2027-03/export?station=" + UUID.randomUUID()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("station"))
                .andExpect(jsonPath("$.detail").value("Diese Station gibt es nicht"));
    }

    @Test
    void wrongInputAndOtherRoles() throws Exception {
        export(PDL_A, "PDL", "/api/schedules/2027-03/export?format=doc").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("format"));
        export(PDL_A, "PDL", "/api/schedules/2027-03/export?variant=5").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("variant"));
        export(PDL_A, "PDL", "/api/schedules/2027-04/export").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für April 2027 gibt es keinen Plan"));
        export(UUID.randomUUID(), "MITARBEITER", "/api/schedules/2027-03/export").andExpect(status().isForbidden());
    }

    private ResultActions export(UUID user, String role, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
