package com.klx.learninghub.catalog.service;

import com.klx.learninghub.catalog.domain.IfcamCategory;
import com.klx.learninghub.catalog.domain.PiforRule;
import com.klx.learninghub.catalog.repository.PiforRuleRepository;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aplicabilidade PIFOR (FD 3.9): regras por prioridade ascendente; ganha a primeira cuja categoria e BU primária
 * coincidem exatamente ({@code *} = qualquer BU) e cuja RoleRegex casa, sem distinguir maiúsculas, com o HR Role
 * (papel em falta = texto vazio). Os códigos do grupo são aparados, sem duplicados e ordenados.
 * Sem regra aplicável: lista vazia e {@code matched=false} (o chamador regista o diagnóstico).
 * <p>Recebe só tipos primitivos para não acoplar o catálogo ao módulo de pessoas.
 */
@Service
@RequiredArgsConstructor
public class PiforRuleEngine {

    private final PiforRuleRepository rules;

    /** Resultado da avaliação. {@code priority}/{@code targetGroup} são nulos quando não há correspondência. */
    public record Result(Integer priority, String targetGroup, List<String> codes, boolean matched) {
        static final Result NONE = new Result(null, null, List.of(), false);
    }

    private record CompiledRule(int priority, IfcamCategory category, String primaryBu, Pattern roleRegex,
                                String targetGroup, List<String> codes) {
    }

    /** Regras já carregadas: use para avaliar muitas pessoas com uma única ida ao banco. */
    public static final class Evaluator {
        private final List<CompiledRule> compiled;

        private Evaluator(List<CompiledRule> compiled) {
            this.compiled = compiled;
        }

        public Result evaluate(boolean internal, String primaryBu, String hrRole) {
            IfcamCategory category = internal ? IfcamCategory.KLX_INT : IfcamCategory.KLX_EXT;
            String role = hrRole == null ? "" : hrRole;
            for (CompiledRule r : compiled) {
                boolean buMatches = "*".equals(r.primaryBu()) || r.primaryBu().equals(primaryBu);
                if (r.category() == category && buMatches && r.roleRegex().matcher(role).find()) {
                    return new Result(r.priority(), r.targetGroup(), r.codes(), true);
                }
            }
            return Result.NONE;
        }
    }

    @Transactional(readOnly = true)
    public Evaluator load() {
        List<CompiledRule> compiled = rules.findAllOrdered().stream().map(PiforRuleEngine::compile).toList();
        return new Evaluator(compiled);
    }

    @Transactional(readOnly = true)
    public Result evaluate(boolean internal, String primaryBu, String hrRole) {
        return load().evaluate(internal, primaryBu, hrRole);
    }

    private static CompiledRule compile(PiforRule r) {
        List<String> codes = r.getTargetGroup().getPiforCodes().stream()
                .flatMap(c -> Arrays.stream(c.split("\\|")))
                .map(String::trim).filter(c -> !c.isEmpty()).distinct().sorted().toList();
        return new CompiledRule(r.getPriority(), r.getCategory(), r.getPrimaryBu(),
                Pattern.compile(r.getRoleRegex(), Pattern.CASE_INSENSITIVE),
                r.getTargetGroup().getTargetGroup(), codes);
    }
}
