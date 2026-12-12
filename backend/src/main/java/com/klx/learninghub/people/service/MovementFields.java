package com.klx.learninghub.people.service;

import com.klx.learninghub.core.error.ApiException;
import com.klx.learninghub.people.domain.Employee;
import com.klx.learninghub.people.domain.EmployeeType;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Colunas do registo de RH (cabeçalhos do KLx360) que um movimento pode alterar diretamente. Email, BU e gestor
 * têm regras próprias (aliases, aliases de BU, ciclos) e são tratados no {@link MovementService}.
 * Cabeçalhos desconhecidos vão para {@code hr_extra} em vez de se perderem.
 */
final class MovementFields {

    record Field(Function<Employee, Object> get, BiConsumer<Employee, String> set) {
    }

    static final Map<String, Field> SIMPLE = new HashMap<>();

    static {
        text("Full Name", Employee::getFullName, Employee::setFullName);
        text("Short Name", Employee::getShortName, Employee::setShortName);
        text("Job Title", Employee::getJobTitle, Employee::setJobTitle);
        text("Role", Employee::getHrRole, Employee::setHrRole);
        text("Team", Employee::getTeam, Employee::setTeam);
        text("Manager", Employee::getManagerNameRaw, Employee::setManagerNameRaw);
        text("Organization", Employee::getOrganization, Employee::setOrganization);
        text("Gender", Employee::getGender, Employee::setGender);
        text("Nationality", Employee::getNationality, Employee::setNationality);
        text("Profile", Employee::getProfile, Employee::setProfile);
        text("Seniority", Employee::getSeniority, Employee::setSeniority);
        text("Internal KLx", Employee::getInternalKlxCode, Employee::setInternalKlxCode);
        text("External KLx", Employee::getExternalKlxCode, Employee::setExternalKlxCode);
        date("Entry Date", Employee::getEntryDate, Employee::setEntryDate);
        date("Leave Date", Employee::getLeaveDate, Employee::setLeaveDate);
        date("Internalization Date", Employee::getInternalizationDate, Employee::setInternalizationDate);
        date("Date Of Birth", Employee::getDateOfBirth, Employee::setDateOfBirth);
        SIMPLE.put("Is Active", new Field(e -> e.isActiveFlag(), (e, v) -> e.setActiveFlag(v != null && Boolean.parseBoolean(v))));
        SIMPLE.put("Employee Type", new Field(Employee::getEmployeeType, (e, v) -> {
            if (v == null) {
                throw new ApiException.BusinessRule("MOVEMENT_INVALID_VALUE", "Employee Type não pode ficar vazio.");
            }
            try {
                e.setEmployeeType(EmployeeType.valueOf(v.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                throw new ApiException.BusinessRule("MOVEMENT_INVALID_VALUE", "Employee Type inválido: " + v);
            }
        }));
    }

    private MovementFields() {
    }

    private static void text(String key, Function<Employee, Object> get, BiConsumer<Employee, String> set) {
        SIMPLE.put(key, new Field(get, set));
    }

    private static void date(String key, Function<Employee, Object> get, BiConsumer<Employee, LocalDate> set) {
        SIMPLE.put(key, new Field(get, (e, v) -> {
            try {
                set.accept(e, v == null ? null : LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v));
            } catch (java.time.format.DateTimeParseException ex) {
                throw new ApiException.BusinessRule("MOVEMENT_INVALID_VALUE", key + " inválida: " + v);
            }
        }));
    }

    /** Valor comparável/auditável: texto aparado ({@code null} se vazio); datas e enums como texto. */
    static String norm(Object v) {
        if (v == null) {
            return null;
        }
        String s = v instanceof Enum<?> en ? en.name() : v.toString().trim();
        return s.isEmpty() ? null : s;
    }
}
