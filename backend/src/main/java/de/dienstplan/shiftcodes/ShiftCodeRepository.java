package de.dienstplan.shiftcodes;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ShiftCodeRepository extends JpaRepository<ShiftCode, UUID> {

    /** Versions valid on the given day, active and retired. Row-level security filters by home a second time. */
    @Query("""
            SELECT s FROM ShiftCode s
            WHERE s.homeId = :homeId AND s.validFrom <= :day AND (s.validTo IS NULL OR s.validTo >= :day)
            """)
    List<ShiftCode> findValidOn(UUID homeId, LocalDate day);

    /** Other active versions with this code that are still valid on or after the given day. */
    @Query("""
            SELECT count(s) > 0 FROM ShiftCode s
            WHERE s.homeId = :homeId AND s.code = :code AND s.active = true AND s.id <> :exceptId
              AND (s.validTo IS NULL OR s.validTo >= :day)
            """)
    boolean activeCodeExists(UUID homeId, String code, LocalDate day, UUID exceptId);
}
