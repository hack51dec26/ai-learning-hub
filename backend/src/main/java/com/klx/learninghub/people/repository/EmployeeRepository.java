package com.klx.learninghub.people.repository;

import com.klx.learninghub.people.domain.Employee;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    /** Identidade por email: trim e sem distinguir maiúsculas (FD 3.3). */
    Optional<Employee> findByPrimaryEmailIgnoreCase(String primaryEmail);

    /** Ids das pessoas com este email (em minúsculas) em Email K Lx, Email, Client Email ou email primário. */
    @Query("""
            select e.employeeId from Employee e
            where lower(e.primaryEmail) = :email or lower(e.emailKlx) = :email
               or lower(e.email) = :email or lower(e.clientEmail) = :email""")
    List<Long> findIdsByAnyEmail(@Param("email") String lowerEmail);

    @Query("select e.employeeId from Employee e where e.ifcamExternalId = :externalId")
    Optional<Long> findIdByIfcamExternalId(@Param("externalId") String externalId);

    /** Pessoas ativas na data (FD 3.3): flag ativa, entrada não posterior e saída ausente ou posterior à data. */
    @Query("""
            select e from Employee e left join fetch e.primaryBu
            where e.isActiveFlag = true
              and (e.entryDate is null or e.entryDate <= :ref)
              and (e.leaveDate is null or e.leaveDate > :ref)
            order by e.employeeId""")
    List<Employee> findActiveOn(@Param("ref") LocalDate ref);

    /** Contagem de ativos na data por BU primária (nulo = Unknown) e tipo. Linhas: [buCode, employeeType, count]. */
    @Query("""
            select b.buCode, e.employeeType, count(e) from Employee e left join e.primaryBu b
            where e.isActiveFlag = true
              and (e.entryDate is null or e.entryDate <= :ref)
              and (e.leaveDate is null or e.leaveDate > :ref)
            group by b.buCode, e.employeeType""")
    List<Object[]> countActiveByBuAndType(@Param("ref") LocalDate ref);

    /** Arestas do grafo de gestão. Linhas: [employeeId, managerId, managerType]. */
    @Query("select e.employeeId, m.employeeId, m.employeeType from Employee e left join e.manager m")
    List<Object[]> findManagerEdges();

    /** Linhas: [employeeId, managerEmailRaw] de quem indica gestor que não foi resolvido no registo de RH. */
    @Query("select e.employeeId, e.managerEmailRaw from Employee e where e.manager is null "
            + "and e.managerEmailRaw is not null and trim(e.managerEmailRaw) <> ''")
    List<Object[]> findUnresolvedManagerRefs();

    @Query("select e from Employee e left join fetch e.primaryBu where e.employeeId in :ids order by e.fullName")
    List<Employee> findAllWithBuByIdIn(@Param("ids") Collection<Long> ids);
}
