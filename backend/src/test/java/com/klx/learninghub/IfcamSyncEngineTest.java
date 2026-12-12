package com.klx.learninghub;

import static org.assertj.core.api.Assertions.assertThat;

import com.klx.learninghub.ifcam.service.IfcamSyncEngine;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Action;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Input;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Params;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.PrevRow;
import com.klx.learninghub.ifcam.service.IfcamSyncEngine.Result;
import com.klx.learninghub.people.service.HrDirectoryFacts.BuStructure;
import com.klx.learninghub.people.service.HrDirectoryFacts.HrPerson;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Regras da sincronização IFCAM (FD 3.5) sem Spring nem banco: cada cenário é uma tabela mínima de entrada. */
class IfcamSyncEngineTest {

    private static final LocalDate REF = LocalDate.of(2026, 12, 10);
    private static final List<String> COLS = List.of("ExternalId", "Login", "LastName", "FirstName", "Mail", "Import_DomainExternalId",
            "Structures.Structure.ExternalId", "Import_CodeProfils", "Prefix", "PositionTitle", "JobStartedOn#", "Category", "ManagerExternalId#", "Code",
            "PasswordClear!", "Gender", "BornOn", "DomainStartedOn#", "StartedOn#", "FinishedOn#", "Language!", "OptionalField1", "OptionalField2",
            "OptionalField3", "OptionalField4#", "OptionalEnumField4#", "OptionalField5", "ImportName");
    private static final Map<String, BuStructure> BUS = Map.of(
            "LCL", new BuStructure("LCL", "KLx_LCL", "I9000035"),
            "CACIB", new BuStructure("CACIB", "KLx_CACIB", "I9000035"));

    private long nextId = 1;

    private PrevRow prev(String ext, int order, String... kv) {
        Map<String, String> f = new LinkedHashMap<>();
        COLS.forEach(c -> f.put(c, ""));
        f.put("ExternalId", ext);
        f.put("Mail", ext.toLowerCase() + "@x.invalid");
        f.put("Login", ext.toLowerCase() + "@x.invalid");
        f.put("Structures.Structure.ExternalId", "KLx_LCL");
        f.put("Import_DomainExternalId", "462");
        f.put("Import_CodeProfils", "Apprenant");
        f.put("Language!", "1");
        f.put("OptionalEnumField4#", "1");
        f.put("ImportName", "Generic");
        for (int i = 0; i < kv.length; i += 2) {
            f.put(kv[i], kv[i + 1]);
        }
        return new PrevRow(ext, order, f);
    }

    private HrPerson hr(String ext, String bu, Long managerId) {
        long id = nextId++;
        return new HrPerson(id, ext == null ? "p" + id + "@x.invalid" : ext.toLowerCase() + "@x.invalid", "Ana Maria Silva", true, "K" + id, null, bu, "Consultant",
                "Developer", LocalDate.of(2024, 1, 1), null, null, true, managerId, "Female", LocalDate.of(1990, 1, 1), ext);
    }

    private HrPerson with(HrPerson p, java.util.function.UnaryOperator<Builder> f) {
        return f.apply(new Builder(p)).build();
    }

    /** Pequeno construtor para alterar um campo de um HrPerson (record). */
    private static final class Builder {
        Long id; String email; String name; boolean internal; String ic; String ec; String bu; String role; String title; LocalDate entry; LocalDate intern;
        LocalDate leave; boolean active; Long mgr; String gender; LocalDate dob; String ext;

        Builder(HrPerson p) {
            id = p.employeeId(); email = p.primaryEmail(); name = p.fullName(); internal = p.internal(); ic = p.internalCode(); ec = p.externalCode(); bu = p.primaryBu();
            role = p.hrRole(); title = p.jobTitle(); entry = p.entryDate(); intern = p.internalizationDate(); leave = p.leaveDate(); active = p.activeFlag();
            mgr = p.managerId(); gender = p.gender(); dob = p.dateOfBirth(); ext = p.ifcamExternalId();
        }

        Builder bu(String v) { bu = v; return this; }
        Builder leave(LocalDate v) { leave = v; return this; }
        Builder active(boolean v) { active = v; return this; }
        Builder intern(LocalDate v) { intern = v; return this; }
        Builder entry(LocalDate v) { entry = v; return this; }
        Builder code(String i, String e) { ic = i; ec = e; return this; }
        Builder mgr(Long v) { mgr = v; return this; }
        Builder title(String v) { title = v; return this; }

        HrPerson build() {
            return new HrPerson(id, email, name, internal, ic, ec, bu, role, title, entry, intern, leave, active, mgr, gender, dob, ext);
        }
    }

    private Result run(List<PrevRow> previous, List<HrPerson> people) {
        return IfcamSyncEngine.run(new Input(COLS, previous, people, BUS, new Params(REF, "462", "NEW-", "2"),
                (internal, bu, role) -> List.of("GRB", "GRA", "GRA"), email -> Optional.empty(), Map.of()));
    }

    private Map<String, String> row(Result r, String ext) {
        return r.rows().stream().filter(x -> x.externalId().equals(ext)).findFirst().orElseThrow().fields();
    }

    // ---------------------------------------------------------------- situações

    @Test
    void novoIngressoGeraNewMaisCodigoEUsaOsValoresPorDefeito() {
        HrPerson p = hr(null, "LCL", null);
        Result r = run(List.of(), List.of(p));
        Map<String, String> row = row(r, "NEW-K1");
        assertThat(row).containsEntry("Import_DomainExternalId", "462").containsEntry("Import_CodeProfils", "Apprenant").containsEntry("Language!", "2")
                .containsEntry("OptionalEnumField4#", "1").containsEntry("Prefix", "2").containsEntry("Gender", "2").containsEntry("ImportName", "Generic")
                .containsEntry("OptionalField4#", "GRA|GRB").containsEntry("JobStartedOn#", "01/01/2024").containsEntry("BornOn", "01/01/1990")
                .containsEntry("Structures.Structure.ExternalId", "KLx_LCL").containsEntry("Category", "KLx_Int").containsEntry("FirstName", "Ana").containsEntry("LastName", "Maria Silva");
        assertThat(r.changes()).singleElement().satisfies(c -> {
            assertThat(c.action()).isEqualTo(Action.ADDED);
            assertThat(c.field()).isEqualTo("*");
            assertThat(c.before()).isEmpty();
            assertThat(c.after()).startsWith("{\"ExternalId\":\"NEW-K1\"");
        });
    }

    @Test
    void novosAcrescentamSeOrdenadosPorExternalIdDepoisDosSobreviventesNaOrdemOriginal() {
        HrPerson a = hr("I2", "LCL", null);
        HrPerson b = hr("I1", "LCL", null);
        HrPerson n1 = with(hr(null, "LCL", null), x -> x.code("K900", null));
        HrPerson n2 = with(hr(null, "LCL", null), x -> x.code("K100", null));
        Result r = run(List.of(prev("I2", 1), prev("I1", 2)), List.of(a, b, n1, n2));
        assertThat(r.rows().stream().map(x -> x.externalId())).containsExactly("I2", "I1", "NEW-K100", "NEW-K900");
        assertThat(r.rows().stream().map(x -> x.order())).containsExactly(1, 2, 3, 4);
    }

    @Test
    void saidaGeraRemovedComALinhaCompletaEPreservaOsOutros() {
        HrPerson gone = with(hr("I1", "LCL", null), x -> x.leave(REF.minusDays(1)));
        HrPerson stays = hr("I2", "LCL", null);
        Result r = run(List.of(prev("I1", 1), prev("I2", 2)), List.of(gone, stays));
        assertThat(r.rows().stream().map(x -> x.externalId())).containsExactly("I2");
        assertThat(r.changes()).anySatisfy(c -> {
            assertThat(c.externalId()).isEqualTo("I1");
            assertThat(c.action()).isEqualTo(Action.REMOVED);
            assertThat(c.field()).isEqualTo("*");
            assertThat(c.before()).contains("\"ExternalId\":\"I1\"");
            assertThat(c.after()).isEmpty();
        });
        // inativo pela flag também sai; saída marcada para o futuro ainda não
        HrPerson inactive = with(hr("I3", "LCL", null), x -> x.active(false));
        HrPerson future = with(hr("I4", "LCL", null), x -> x.leave(REF.plusDays(1)));
        Result r2 = run(List.of(prev("I3", 1), prev("I4", 2)), List.of(inactive, future));
        assertThat(r2.rows().stream().map(x -> x.externalId())).containsExactly("I4");
    }

    @Test
    void ausenteDoRhSemSaidaPreservaALinhaERegistaExcecao() {
        Result r = run(List.of(prev("I9", 1, "PositionTitle", "Antigo")), List.of());
        assertThat(row(r, "I9")).containsEntry("PositionTitle", "Antigo");
        assertThat(r.exceptions()).anySatisfy(e -> assertThat(e.code()).isEqualTo("ABSENT_FROM_HR"));
        assertThat(r.changes()).isEmpty();
    }

    @Test
    void buDesconhecidaPoeEmQuarentenaOsNovosEPreservaOsExistentes() {
        HrPerson newcomer = with(hr(null, null, null), x -> x.bu(null));
        HrPerson existing = with(hr("I1", "LCL", null), x -> x.bu("ZZZ"));   // BU sem estrutura IFCAM
        Result r = run(List.of(prev("I1", 1, "PositionTitle", "Antigo", "Structures.Structure.ExternalId", "KLx_LCL")), List.of(newcomer, existing));
        assertThat(r.quarantine()).singleElement().satisfies(q -> assertThat(q.reason()).isEqualTo("UNKNOWN_BU"));
        assertThat(r.rows().stream().map(x -> x.externalId())).containsExactly("I1");
        assertThat(row(r, "I1")).containsEntry("PositionTitle", "Antigo").containsEntry("Structures.Structure.ExternalId", "KLx_LCL");
        assertThat(r.exceptions()).anySatisfy(e -> assertThat(e.code()).isEqualTo("UNKNOWN_BU"));
    }

    @Test
    void existenteMantemExternalIdLinguaProfileEOptionalEnumVazio() {
        HrPerson p = hr("I1", "LCL", null);
        Result r = run(List.of(prev("I1", 1, "Language!", "1", "OptionalEnumField4#", "", "Import_CodeProfils", "Manager", "Gender", "1", "Prefix", "1", "BornOn", "02/02/1980")), List.of(p));
        assertThat(row(r, "I1")).containsEntry("ExternalId", "I1").containsEntry("Language!", "1").containsEntry("OptionalEnumField4#", "")
                .containsEntry("Import_CodeProfils", "Manager").containsEntry("Gender", "1").containsEntry("Prefix", "1").containsEntry("BornOn", "02/02/1980");
        // língua inválida ou em branco passa a 2; a presença 0/1 existente nunca é reescrita
        Result r2 = run(List.of(prev("I1", 1, "Language!", "9", "OptionalEnumField4#", " 0 ")), List.of(p));
        assertThat(row(r2, "I1")).containsEntry("Language!", "2").containsEntry("OptionalEnumField4#", "0");
    }

    @Test
    void passwordEOptionalField5LimpamSeEImportNameEGenerico() {
        Result r = run(List.of(prev("I1", 1, "PasswordClear!", "segredo", "OptionalField5", "x", "ImportName", "Outro")), List.of(hr("I1", "LCL", null)));
        assertThat(row(r, "I1")).containsEntry("PasswordClear!", "").containsEntry("OptionalField5", "").containsEntry("ImportName", "Generic");
    }

    @Test
    void internalizacaoPreservaExternalIdEAplicaADataDeInternalizacaoAntesDaEntrada() {
        HrPerson p = with(hr("I7", "LCL", null), x -> x.intern(LocalDate.of(2026, 12, 2)).entry(LocalDate.of(2024, 1, 15)).code("K45", null));
        Result r = run(List.of(prev("I7", 1, "Code", "X45", "Category", "KLx_Ext", "JobStartedOn#", "15/01/2024")), List.of(p));
        assertThat(row(r, "I7")).containsEntry("ExternalId", "I7").containsEntry("Code", "K45").containsEntry("Category", "KLx_Int").containsEntry("JobStartedOn#", "02/12/2026");
        assertThat(r.changes().stream().filter(c -> c.action() == Action.MODIFIED).map(c -> c.field())).contains("Code", "Category", "JobStartedOn#");
    }

    @Test
    void semDatasPreservaOValorExistente() {
        HrPerson p = with(hr("I1", "LCL", null), x -> x.entry(null).intern(null));
        assertThat(row(run(List.of(prev("I1", 1, "JobStartedOn#", "01/01/2000")), List.of(p)), "I1")).containsEntry("JobStartedOn#", "01/01/2000");
    }

    @Test
    void inalteradoNaoGeraAlteracoesDeNegocioAindaQueOsCodigosPiforVenhamEmOutraOrdem() {
        HrPerson p = hr("I1", "LCL", null);
        PrevRow row = prev("I1", 1, "FirstName", "Ana", "LastName", "Maria Silva", "Code", "K1", "Category", "KLx_Int", "PositionTitle", "Developer",
                "JobStartedOn#", "01/01/2024", "OptionalField4#", "GRB|GRA|GRB", "ManagerExternalId#", "I9000035");
        Result r = run(List.of(row, prev("I9000035", 2)), List.of(p, hr("I9000035", "LCL", null)));
        assertThat(r.changes().stream().filter(c -> c.externalId().equals("I1"))).isEmpty();
    }

    // ---------------------------------------------------------------- gestores

    @Test
    void gestorAtivoComIdentidadeNoDiretorioEUsado() {
        HrPerson boss = hr("I1", "LCL", null);
        HrPerson emp = hr("I2", "LCL", boss.employeeId());
        assertThat(row(run(List.of(prev("I1", 1), prev("I2", 2)), List.of(boss, emp)), "I2")).containsEntry("ManagerExternalId#", "I1");
    }

    @Test
    void gestorSemIdentidadeOuSaidoUsaOPrmENuncaUmGestorSaido() {
        HrPerson noIdentity = hr(null, "LCL", null);   // gestor ativo mas sem ExternalId e sem BU exportável
        HrPerson departed = with(hr("I1", "LCL", null), x -> x.leave(REF.minusDays(5)));
        HrPerson prm = hr("I9000035", "LCL", null);
        HrPerson e1 = hr("I2", "LCL", noIdentity.employeeId());
        HrPerson e2 = hr("I3", "LCL", departed.employeeId());
        Result r = run(List.of(prev("I1", 1), prev("I9000035", 2), prev("I2", 3), prev("I3", 4)), List.of(noIdentity, departed, prm, e1, e2));
        // o sem identidade entra como novo (NEW-…): fica disponível; o saído nunca é gestor, cai no PRM
        assertThat(row(r, "I3")).containsEntry("ManagerExternalId#", "I9000035");
        assertThat(row(r, "I2").get("ManagerExternalId#")).startsWith("NEW-");
    }

    @Test
    void prmQueEOProprioOuNaoExisteDeixaEmBrancoERegistaExcecao() {
        HrPerson prm = hr("I9000035", "LCL", null);   // o PRM é ele próprio, sem gestor
        Result r = run(List.of(prev("I9000035", 1, "ManagerExternalId#", "I9000035")), List.of(prm));
        assertThat(row(r, "I9000035")).containsEntry("ManagerExternalId#", "");
        assertThat(r.exceptions()).anySatisfy(e -> assertThat(e.code()).isEqualTo("MANAGER_UNAVAILABLE"));
        // sem PRM no diretório final
        HrPerson emp = hr("I2", "LCL", null);
        Result r2 = run(List.of(prev("I2", 1)), List.of(emp));
        assertThat(row(r2, "I2")).containsEntry("ManagerExternalId#", "");
        assertThat(r2.exceptions()).anySatisfy(e -> assertThat(e.code()).isEqualTo("MANAGER_UNAVAILABLE"));
    }

    @Test
    void cicloDeGestoresCortaAArestaDaLinhaMaisAntigaEReporta() {
        HrPerson a = hr("I1", "LCL", null);
        HrPerson b = hr("I2", "LCL", a.employeeId());
        HrPerson c = hr("I3", "LCL", b.employeeId());
        a = with(a, x -> x.mgr(c.employeeId()));   // I1 → I3 → I2 → I1
        Result r = run(List.of(prev("I1", 1), prev("I2", 2), prev("I3", 3)), List.of(a, b, c));
        assertThat(row(r, "I1")).containsEntry("ManagerExternalId#", "");   // a mais antiga perde a aresta
        assertThat(row(r, "I2")).containsEntry("ManagerExternalId#", "I1");
        assertThat(row(r, "I3")).containsEntry("ManagerExternalId#", "I2");
        assertThat(r.exceptions()).anySatisfy(e -> {
            assertThat(e.code()).isEqualTo("MANAGER_CYCLE");
            assertThat(e.externalId()).isEqualTo("I1");
        });
        assertThat(r.counts().get("managerCyclesCut")).isEqualTo(1);
    }

    @Test
    void referenciaDeGestorDeLinhaPreservadaParaForaDoDiretorioELimpa() {
        Result r = run(List.of(prev("I1", 1, "ManagerExternalId#", "I404")), List.of());   // ausente do RH: preservada, mas a referência é inválida
        assertThat(row(r, "I1")).containsEntry("ManagerExternalId#", "");
        assertThat(r.exceptions()).extracting(e -> e.code()).contains("ABSENT_FROM_HR", "MANAGER_INVALID_REFERENCE");
    }

    // ---------------------------------------------------------------- ExternalId gerados

    @Test
    void externalIdGeradosEmConflitoSaoRecusados() {
        HrPerson a = with(hr(null, "LCL", null), x -> x.code("K5", null));
        HrPerson b = with(hr(null, "CACIB", null), x -> x.code("K5", null));   // mesmo código → mesmo NEW-K5
        HrPerson clash = with(hr(null, "LCL", null), x -> x.code("K7", null));
        Result r = run(List.of(prev("NEW-K7", 1)), List.of(a, b, clash));   // NEW-K7 já existe no diretório anterior
        assertThat(r.quarantine()).extracting(q -> q.reason()).containsOnly("CONFLICTING_EXTERNAL_ID");
        assertThat(r.quarantine()).hasSize(3);
        assertThat(r.rows().stream().map(x -> x.externalId())).doesNotContain("NEW-K5");
    }

    @Test
    void semCodigoNaoSeGeraExternalId() {
        HrPerson p = with(hr(null, "LCL", null), x -> x.code(null, null));
        Result r = run(List.of(), List.of(p));
        assertThat(r.quarantine()).singleElement().satisfies(q -> assertThat(q.reason()).isEqualTo("MISSING_CODE"));
    }

    @Test
    void categoriaEPiforSeguemOCurrentHr() {
        HrPerson ext = with(hr("I1", "LCL", null), x -> x.code(null, "X1"));
        Builder b = new Builder(ext);
        b.internal = false;
        Result r = run(List.of(prev("I1", 1, "Category", "KLx_Int")), List.of(b.build()));
        assertThat(row(r, "I1")).containsEntry("Category", "KLx_Ext").containsEntry("Code", "X1");
        List<String> fields = new ArrayList<>(r.changes().stream().map(c -> c.field()).toList());
        assertThat(fields).contains("Category", "Code");
    }
}
