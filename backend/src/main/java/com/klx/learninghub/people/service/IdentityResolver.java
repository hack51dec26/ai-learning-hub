package com.klx.learninghub.people.service;

import com.klx.learninghub.people.repository.EmployeeContractHistoryRepository;
import com.klx.learninghub.people.repository.EmployeeEmailAliasRepository;
import com.klx.learninghub.people.repository.EmployeeRepository;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolução de identidade (FD 3.3). A única chave é o email, aparado e sem distinguir maiúsculas, comparado com
 * Email K Lx, Email e Client Email do registo de RH; aliases históricos só entram via o histórico contratual
 * (PersonReference) e via movimentos já aplicados (employee_email_alias). Nomes nunca identificam ninguém.
 * <p>Todas as moradas dadas têm de identificar a MESMA pessoa: se identificarem pessoas diferentes o resultado é
 * {@code AMBIGUOUS} e fica por resolver (o chamador regista o diagnóstico); nunca se escolhe uma ao acaso.
 */
@Service
@RequiredArgsConstructor
public class IdentityResolver {

    public enum Status { FOUND, AMBIGUOUS, NOT_FOUND }

    /** {@code employeeId} só existe quando {@code status == FOUND}. */
    public record Resolution(Status status, Long employeeId, Set<Long> candidates) {
        public boolean found() {
            return status == Status.FOUND;
        }
    }

    private final EmployeeRepository employees;
    private final EmployeeEmailAliasRepository aliases;
    private final EmployeeContractHistoryRepository history;

    @Transactional(readOnly = true)
    public Resolution resolve(String email) {
        return resolveAll(java.util.Collections.singletonList(email));
    }

    /** Resolve várias moradas da mesma linha (ex.: Email e IFCAM Email); moradas em branco são ignoradas. */
    @Transactional(readOnly = true)
    public Resolution resolveAll(Collection<String> emails) {
        Set<Long> candidates = new LinkedHashSet<>();
        for (String raw : emails) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String email = raw.trim().toLowerCase(Locale.ROOT);
            candidates.addAll(employees.findIdsByAnyEmail(email));
            candidates.addAll(aliases.findEmployeeIdsByEmail(email));
            candidates.addAll(history.findEmployeeIdsByEmail(email));
        }
        if (candidates.isEmpty()) {
            return new Resolution(Status.NOT_FOUND, null, candidates);
        }
        if (candidates.size() > 1) {
            return new Resolution(Status.AMBIGUOUS, null, candidates);
        }
        return new Resolution(Status.FOUND, candidates.iterator().next(), candidates);
    }

    /**
     * Identificador secundário (ExternalId IFCAM): só corrobora. Nunca estabelece uma ligação sozinho
     * (FD 3.3), por isso é usado apenas para detetar conflito com a ligação por email.
     */
    @Transactional(readOnly = true)
    public java.util.Optional<Long> employeeIdByIfcamExternalId(String externalId) {
        return externalId == null || externalId.isBlank() ? java.util.Optional.empty()
                : employees.findIdByIfcamExternalId(externalId.trim());
    }
}
