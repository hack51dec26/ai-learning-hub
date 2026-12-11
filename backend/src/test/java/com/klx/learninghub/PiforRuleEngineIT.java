package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;

import com.klx.learninghub.catalog.service.PiforRuleEngine;
import com.klx.learninghub.support.AbstractIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/** FD 3.9: as 9 regras PIFOR por prioridade ascendente, contra a RoleRegex do HR Role. */
@Transactional
class PiforRuleEngineIT extends AbstractIntegrationTest {

    @Autowired
    PiforRuleEngine engine;

    private void expect(boolean internal, String bu, String role, int priority, String group) {
        var r = engine.evaluate(internal, bu, role);
        assertThat(r.matched()).as("%s/%s/%s", internal, bu, role).isTrue();
        assertThat(r.priority()).as("prioridade de %s/%s/%s", internal, bu, role).isEqualTo(priority);
        assertThat(r.targetGroup()).isEqualTo(group);
    }

    @Test
    void asNoveRegrasCadaUmaPeloSeuCaminho() {
        expect(true, "Corporate Services", "Head Of Risk", 10, "CS - Risk (HeadOf)");
        expect(true, "Corporate Services", "Risk Assistant", 20, "CS - Risk (Assistant)");
        expect(true, "CACIB", "PRM", 25, "PRM CACIB");
        expect(true, "LCL", "Head Of Sourcing", 30, "HeadOf+PRM+Sourcing+Facilities+Procurement");
        expect(true, "Corporate Services", "Consultant", 40, "CS-All");
        expect(true, "CACIB", "Consultant", 50, "Operational CACIB");
        expect(true, "LCL", "Consultant", 60, "Operational (w/o CACIB)");
        expect(false, "CACIB", "Consultant", 70, "KLx-ext CACIB");
        expect(false, "LCL", "Consultant", 80, "KLx-ext (W/o CACIB)");
    }

    @Test
    void prioridadeMaisBaixaGanhaMesmoQuandoVariasCasam() {
        // "Head Of" casa a regra 10 (CS) e a 30 (qualquer BU): ganha a 10.
        expect(true, "Corporate Services", "Head Of Risk", 10, "CS - Risk (HeadOf)");
        // Mesmo papel noutra BU só casa a 30.
        expect(true, "LCL", "Head Of Risk", 30, "HeadOf+PRM+Sourcing+Facilities+Procurement");
        // PRM em CACIB: a 25 vem antes da 30.
        expect(true, "CACIB", "PRM", 25, "PRM CACIB");
    }

    @Test
    void regexSemDistinguirMaiusculasEPapelEmFaltaETextoVazio() {
        expect(true, "LCL", "HEAD OF FACILITIES", 30, "HeadOf+PRM+Sourcing+Facilities+Procurement");
        expect(true, "LCL", null, 60, "Operational (w/o CACIB)");
        expect(true, "LCL", "", 60, "Operational (w/o CACIB)");
    }

    @Test
    void semBuPrimariaSoCasaRegrasComAsterisco() {
        expect(true, null, "Consultant", 60, "Operational (w/o CACIB)");
        expect(false, null, "Consultant", 80, "KLx-ext (W/o CACIB)");
    }

    @Test
    void codigosSaoOrdenadosESemDuplicados() {
        var codes = engine.evaluate(true, "CACIB", "PRM").codes();
        assertThat(codes).containsExactly("GRCIN1", "GRCOQ1", "GRETH1", "GRFCY1", "GRFRE1", "GRGDP1", "GRLCI1", "GRLUC1", "GRLUC2", "GRM36A", "GRTASA");
        assertThat(codes).doesNotHaveDuplicates().isSorted();
        assertThat(engine.evaluate(false, "CACIB", "x").codes()).isEqualTo(List.of("GRGDP1", "GRM36A", "GRTASA"));
    }
}
