package com.klx.learninghub.people.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Leitura do registo de RH e da estrutura de BU para outros módulos (diretório IFCAM), sem expor entidades. Inclui inativos. */
@Service
@RequiredArgsConstructor
public class HrDirectoryFacts {

    public record HrPerson(Long employeeId, String primaryEmail, String fullName, boolean internal, String internalCode, String externalCode,
                           String primaryBu, String hrRole, String jobTitle, LocalDate entryDate, LocalDate internalizationDate,
                           LocalDate leaveDate, boolean activeFlag, Long managerId, String gender, LocalDate dateOfBirth, String ifcamExternalId) {

        /** Regra de população ativa do FD (3.4): flag, entrada ≤ data, saída em falta ou posterior. */
        public boolean activeOn(LocalDate ref) {
            return activeFlag && (entryDate == null || !entryDate.isAfter(ref)) && (leaveDate == null || leaveDate.isAfter(ref));
        }

        /** Evidência de saída: inativo, ou data de saída já atingida. */
        public boolean departedOn(LocalDate ref) {
            return !activeFlag || (leaveDate != null && !leaveDate.isAfter(ref));
        }
    }

    public record BuStructure(String buCode, String ifcamStructure, String prmFallbackExternalId) {
    }

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<HrPerson> all() {
        return jdbc.query("select employee_id, primary_email, full_name, employee_type::text, internal_klx_code, external_klx_code, primary_bu, hr_role, job_title, "
                + "entry_date, internalization_date, leave_date, is_active_flag, manager_id, gender, date_of_birth, ifcam_external_id from employee order by employee_id",
                (rs, i) -> new HrPerson(rs.getLong(1), rs.getString(2), rs.getString(3), "INTERNAL".equals(rs.getString(4)), blank(rs.getString(5)), blank(rs.getString(6)),
                        rs.getString(7), rs.getString(8), rs.getString(9), rs.getObject(10, LocalDate.class), rs.getObject(11, LocalDate.class),
                        rs.getObject(12, LocalDate.class), rs.getBoolean(13), rs.getObject(14) == null ? null : rs.getLong(14), rs.getString(15),
                        rs.getObject(16, LocalDate.class), rs.getString(17)));
    }

    @Transactional(readOnly = true)
    public Map<String, BuStructure> businessUnits() {
        Map<String, BuStructure> m = new HashMap<>();
        jdbc.query("select bu_code, ifcam_structure, prm_fallback_external_id from business_unit",
                rs -> { m.put(rs.getString(1), new BuStructure(rs.getString(1), rs.getString(2), rs.getString(3))); });
        return m;
    }

    /** Movimento aplicado por colaborador, para ligar cada alteração do relatório ao seu MovementID. */
    @Transactional(readOnly = true)
    public Map<Long, String> appliedMovementByEmployee() {
        Map<Long, String> m = new HashMap<>();
        jdbc.query("select employee_id, movement_id from employee_movement where applied_at is not null and employee_id is not null order by movement_id",
                rs -> { m.put(rs.getLong(1), rs.getString(2)); });
        return m;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
