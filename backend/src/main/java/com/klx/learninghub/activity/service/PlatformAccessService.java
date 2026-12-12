package com.klx.learninghub.activity.service;

import com.klx.learninghub.activity.domain.AccessState;
import com.klx.learninghub.activity.domain.PlatformAccess;
import com.klx.learninghub.activity.repository.PlatformAccessRepository;
import com.klx.learninghub.people.service.ActivePopulationService;
import com.klx.learninghub.shared.domain.Provider;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acesso a plataformas (AT11). Mantém DISTINTAS duas coisas: a <b>associação</b>, evidenciada por atividade importada,
 * e o <b>direito de acesso</b> (licença), que só existe se for fornecido em Platform_Access. Sem estado fornecido
 * é {@code UNKNOWN}; a atividade sozinha nunca concede nem presume acesso.
 */
@Service
@RequiredArgsConstructor
public class PlatformAccessService {

    public record Association(boolean evidenced, long activityRecords, LocalDate lastActivityDate) {
    }

    public record Entitlement(String state, LocalDate renewalDate, String provenance) {
    }

    public record ProviderView(Provider provider, Association association, Entitlement entitlement) {
    }

    public record ProviderTotals(Provider provider, long activeEmployees, long associated, long entitlementActive,
                                 long entitlementInactive, long entitlementUnknown, long associatedWithoutEntitlement) {
    }

    private final PlatformAccessRepository accesses;
    private final JdbcTemplate jdbc;
    private final ActivePopulationService population;

    @Transactional(readOnly = true)
    public List<ProviderView> forEmployee(Long employeeId) {
        Map<Provider, PlatformAccess> byProvider = new HashMap<>();
        accesses.findByEmployeeId(employeeId).forEach(a -> byProvider.put(a.getProvider(), a));
        Map<String, Object[]> activity = new HashMap<>();
        jdbc.query("""
                select provider::text, count(*), max(activity_date) from learning_activity
                where employee_id = ? and identity_status = 'RESOLVED' group by provider""",
                rs -> {
                    activity.put(rs.getString(1), new Object[] {rs.getLong(2), rs.getObject(3, LocalDate.class)});
                }, employeeId);
        List<ProviderView> out = new ArrayList<>();
        for (Provider p : Provider.values()) {
            Object[] act = activity.get(p.name());
            Association assoc = act == null ? new Association(false, 0, null) : new Association(true, (Long) act[0], (LocalDate) act[1]);
            PlatformAccess a = byProvider.get(p);
            Entitlement ent = a == null ? new Entitlement("UNKNOWN", null, null)
                    : new Entitlement(a.getState().name(), a.getRenewalDate(), a.getProvenance());
            out.add(new ProviderView(p, assoc, ent));
        }
        return out;
    }

    /** Visão da organização (TRAINING): por fornecedor, entre as pessoas ativas na data de referência. */
    @Transactional(readOnly = true)
    public List<ProviderTotals> overview() {
        Set<Long> active = population.activeEmployeeIds();
        Long[] ids = active.toArray(Long[]::new);
        List<ProviderTotals> out = new ArrayList<>();
        for (Provider p : Provider.values()) {
            long associated = count("select count(distinct employee_id) from learning_activity where provider = ?::provider and identity_status = 'RESOLVED' and employee_id = any(?)", p, ids);
            long act = count("select count(*) from platform_access where provider = ?::provider and state = 'ACTIVE' and employee_id = any(?)", p, ids);
            long inact = count("select count(*) from platform_access where provider = ?::provider and state = 'INACTIVE' and employee_id = any(?)", p, ids);
            long assocNoEnt = count("""
                    select count(distinct a.employee_id) from learning_activity a
                    where a.provider = ?::provider and a.identity_status = 'RESOLVED' and a.employee_id = any(?)
                      and not exists (select 1 from platform_access x where x.employee_id = a.employee_id and x.provider = a.provider)""", p, ids);
            out.add(new ProviderTotals(p, active.size(), associated, act, inact, active.size() - act - inact, assocNoEnt));
        }
        return out;
    }

    private long count(String sql, Provider p, Long[] ids) {
        return jdbc.query(con -> {
            var ps = con.prepareStatement(sql);
            ps.setString(1, p.name());
            ps.setArray(2, con.createArrayOf("bigint", ids));
            return ps;
        }, rs -> {
            rs.next();
            return rs.getLong(1);
        });
    }
}
