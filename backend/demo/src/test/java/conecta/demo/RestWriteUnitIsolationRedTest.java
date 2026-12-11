package conecta.demo;

import conecta.demo.model.Chave;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Turma;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.security.JwtService;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RED da Etapa 2-C.9-A: as escritas REST devem ficar limitadas à unidade do
 * usuário autenticado. Este arquivo usa a cadeia HTTP real e não chama services
 * diretamente. As falhas cross-unit são intencionais até a correção de produção.
 */
@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-2c9a",
        "spring.datasource.url=jdbc:h2:mem:rest-write-unit-red;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class RestWriteUnitIsolationRedTest {

    private static final AtomicLong NEXT_FIXTURE = new AtomicLong(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private UnidadeRepository unidades;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SalaRepository salas;
    @Autowired private TurmaRepository turmas;
    @Autowired private ReservaRepository reservas;
    @Autowired private ChaveRepository chaves;
    @Autowired private NotificacaoRepository notificacoes;

    private Fixture f;

    @BeforeEach
    void prepararFixtureIsolada() {
        long base = 910000L + NEXT_FIXTURE.getAndIncrement() * 1000L;

        Unidade unidadeA = unidade(base + 1, "2C9A Unidade A");
        Unidade unidadeB = unidade(base + 2, "2C9A Unidade B");
        unidades.saveAllAndFlush(List.of(unidadeA, unidadeB));

        Usuario coordenadorA = usuario(base + 10, "coord.a." + base, Perfil.COORDENADOR, unidadeA.getId());
        Usuario recepcaoA = usuario(base + 11, "recepcao.a." + base, Perfil.RECEPCAO, unidadeA.getId());
        Usuario instrutorA = usuario(base + 12, "instrutor.a." + base, Perfil.INSTRUTOR, unidadeA.getId());
        Usuario instrutorA2 = usuario(base + 13, "instrutor.a2." + base, Perfil.INSTRUTOR, unidadeA.getId());
        Usuario instrutorB = usuario(base + 14, "instrutor.b." + base, Perfil.INSTRUTOR, unidadeB.getId());
        Usuario admin = usuario(base + 15, "admin." + base, Perfil.ADMIN, unidadeA.getId());
        usuarios.saveAllAndFlush(List.of(coordenadorA, recepcaoA, instrutorA, instrutorA2, instrutorB, admin));

        Sala salaA = sala(base + 20, unidadeA.getId(), "Sala A");
        Sala salaB = sala(base + 21, unidadeB.getId(), "Sala B");
        salas.saveAllAndFlush(List.of(salaA, salaB));

        Turma turmaA = turma(base + 30, unidadeA.getId(), instrutorA.getId(), "TURMA-A-" + base);
        Turma turmaB = turma(base + 31, unidadeB.getId(), instrutorB.getId(), "TURMA-B-" + base);
        turmas.saveAllAndFlush(List.of(turmaA, turmaB));

        Chave chaveA = chave(base + 40, unidadeA.getId(), salaA.getId(), "CHAVE-A-" + base);
        Chave chaveB = chave(base + 41, unidadeB.getId(), salaB.getId(), "CHAVE-B-" + base);
        chaves.saveAllAndFlush(List.of(chaveA, chaveB));

        f = new Fixture(
                unidadeA, unidadeB, coordenadorA, recepcaoA, instrutorA, instrutorA2,
                instrutorB, admin, salaA, salaB, turmaA, turmaB, chaveA, chaveB);
    }

    // ---------------------------------------------------------------------
    // Salas
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("coordenador nao cria sala em outra unidade")
    void coordenadorNaoCriaSalaEmOutraUnidade() throws Exception {
        long antes = salas.count();

        mockMvc.perform(post("/api/salas")
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salaJson(f.unidadeB.getId(), "Sala invasao")))
                .andExpect(status().isForbidden());

        assertThat(salas.count()).isEqualTo(antes);
        assertThat(salas.findByUnidadeId(f.unidadeB.getId()))
                .noneMatch(s -> "Sala invasao".equals(s.getNome()));
    }

    @Test
    @DisplayName("coordenador nao exclui sala de outra unidade")
    void coordenadorNaoExcluiSalaDeOutraUnidade() throws Exception {
        Sala antes = salas.findById(f.salaB.getId()).orElseThrow();

        mockMvc.perform(delete("/api/salas/{id}", f.salaB.getId())
                        .header("Authorization", bearer(f.coordenadorA)))
                .andExpect(status().isForbidden());

        assertThat(salas.findById(f.salaB.getId())).isPresent()
                .get().extracting(Sala::getUnidadeId).isEqualTo(antes.getUnidadeId());
    }

    @Test
    @DisplayName("coordenador nao atualiza sala de outra unidade")
    void coordenadorNaoAtualizaSalaDeOutraUnidade() throws Exception {
        String nomeAntes = salas.findById(f.salaB.getId()).orElseThrow().getNome();

        mockMvc.perform(put("/api/salas/{id}", f.salaB.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salaJson(f.unidadeB.getId(), "Sala B adulterada")))
                .andExpect(status().isForbidden());

        assertThat(salas.findById(f.salaB.getId()).orElseThrow().getNome()).isEqualTo(nomeAntes);
    }

    @Test
    @DisplayName("coordenador nao reatribui sala propria para outra unidade")
    void coordenadorNaoReatribuiSalaPropriaParaOutraUnidade() throws Exception {
        mockMvc.perform(put("/api/salas/{id}", f.salaA.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salaJson(f.unidadeB.getId(), "Sala A movida")))
                .andExpect(status().isForbidden());

        assertThat(salas.findById(f.salaA.getId()).orElseThrow().getUnidadeId())
                .isEqualTo(f.unidadeA.getId());
    }

    @Test
    @DisplayName("coordenador atualiza sala da propria unidade")
    void coordenadorAtualizaSalaDaPropriaUnidade() throws Exception {
        mockMvc.perform(put("/api/salas/{id}", f.salaA.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salaJson(f.unidadeA.getId(), "Sala A atualizada")))
                .andExpect(status().isOk());

        assertThat(salas.findById(f.salaA.getId()).orElseThrow().getNome())
                .isEqualTo("Sala A atualizada");
    }

    @Test
    @DisplayName("admin pode criar sala em outra unidade")
    void adminPodeCriarSalaEmOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/salas")
                        .header("Authorization", bearer(f.admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salaJson(f.unidadeB.getId(), "Sala admin")))
                .andExpect(status().isCreated());

        assertThat(salas.findByUnidadeId(f.unidadeB.getId()))
                .anyMatch(s -> "Sala admin".equals(s.getNome()));
    }

    // ---------------------------------------------------------------------
    // Turmas
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("coordenador nao cria turma em outra unidade")
    void coordenadorNaoCriaTurmaEmOutraUnidade() throws Exception {
        long antes = turmas.count();

        mockMvc.perform(post("/api/turmas")
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(turmaJson(f.unidadeB.getId(), f.instrutorB.getId(), "TURMA-INVASAO")))
                .andExpect(status().isForbidden());

        assertThat(turmas.count()).isEqualTo(antes);
        assertThat(turmas.findByCodigo("TURMA-INVASAO")).isEmpty();
    }

    @Test
    @DisplayName("coordenador nao atualiza turma de outra unidade")
    void coordenadorNaoAtualizaTurmaDeOutraUnidade() throws Exception {
        String nomeAntes = turmas.findById(f.turmaB.getId()).orElseThrow().getNome();

        mockMvc.perform(put("/api/turmas/{id}", f.turmaB.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(turmaJson(f.unidadeB.getId(), f.instrutorB.getId(), "Turma B adulterada")))
                .andExpect(status().isForbidden());

        assertThat(turmas.findById(f.turmaB.getId()).orElseThrow().getNome()).isEqualTo(nomeAntes);
    }

    @Test
    @DisplayName("coordenador nao reatribui turma propria para outra unidade")
    void coordenadorNaoReatribuiTurmaPropriaParaOutraUnidade() throws Exception {
        mockMvc.perform(put("/api/turmas/{id}", f.turmaA.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(turmaJson(f.unidadeB.getId(), f.instrutorB.getId(), "Turma A movida")))
                .andExpect(status().isForbidden());

        assertThat(turmas.findById(f.turmaA.getId()).orElseThrow().getUnidadeId())
                .isEqualTo(f.unidadeA.getId());
    }

    @Test
    @DisplayName("coordenador nao exclui turma de outra unidade")
    void coordenadorNaoExcluiTurmaDeOutraUnidade() throws Exception {
        mockMvc.perform(delete("/api/turmas/{id}", f.turmaB.getId())
                        .header("Authorization", bearer(f.coordenadorA)))
                .andExpect(status().isForbidden());

        assertThat(turmas.findById(f.turmaB.getId())).isPresent();
    }

    @Test
    @DisplayName("coordenador atualiza turma da propria unidade")
    void coordenadorAtualizaTurmaDaPropriaUnidade() throws Exception {
        mockMvc.perform(put("/api/turmas/{id}", f.turmaA.getId())
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(turmaJson(f.unidadeA.getId(), f.instrutorA.getId(), "Turma A atualizada")))
                .andExpect(status().isOk());

        assertThat(turmas.findById(f.turmaA.getId()).orElseThrow().getNome())
                .isEqualTo("Turma A atualizada");
    }

    @Test
    @DisplayName("admin pode criar turma em outra unidade")
    void adminPodeCriarTurmaEmOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/turmas")
                        .header("Authorization", bearer(f.admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(turmaJson(f.unidadeB.getId(), f.instrutorB.getId(), "TURMA-ADMIN")))
                .andExpect(status().isCreated());

        assertThat(turmas.findByCodigo("TURMA-ADMIN")).isNotEmpty();
    }

    // ---------------------------------------------------------------------
    // Reservas
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("coordenador nao cria reserva em sala de outra unidade")
    void coordenadorNaoCriaReservaEmSalaDeOutraUnidade() throws Exception {
        long antes = reservas.count();

        mockMvc.perform(post("/api/reservas")
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservaJson(f.salaB.getId(), f.turmaB.getId(), f.unidadeB.getId())))
                .andExpect(status().isForbidden());

        assertThat(reservas.count()).isEqualTo(antes);
    }

    @Test
    @DisplayName("coordenador nao cria reserva quando unidade diverge da sala")
    void coordenadorNaoCriaReservaComUnidadeDivergenteDaSala() throws Exception {
        long antes = reservas.count();

        mockMvc.perform(post("/api/reservas")
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservaJson(f.salaB.getId(), f.turmaB.getId(), f.unidadeA.getId())))
                .andExpect(status().isConflict());

        assertThat(reservas.count()).isEqualTo(antes);
    }

    @Test
    @DisplayName("coordenador nao atualiza reserva de outra unidade")
    void coordenadorNaoAtualizaReservaDeOutraUnidade() throws Exception {
        var reserva = reserva(f.salaB.getId(), f.turmaB.getId(), f.unidadeB.getId());
        reserva.setId(f.turmaB.getId() + 100L);
        reservas.saveAndFlush(reserva);
        long id = reserva.getId();
        String turnoAntes = reservas.findById(id).orElseThrow().getTurno();

        mockMvc.perform(put("/api/reservas/{id}", id)
                        .header("Authorization", bearer(f.coordenadorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservaJson(f.salaB.getId(), f.turmaB.getId(), f.unidadeB.getId(), "Matutino")))
                .andExpect(status().isForbidden());

        assertThat(reservas.findById(id).orElseThrow().getTurno()).isEqualTo(turnoAntes);
    }

    @Test
    @DisplayName("coordenador nao cancela reserva de outra unidade")
    void coordenadorNaoCancelaReservaDeOutraUnidade() throws Exception {
        var reserva = reserva(f.salaB.getId(), f.turmaB.getId(), f.unidadeB.getId());
        reserva.setId(f.turmaB.getId() + 101L);
        reservas.saveAndFlush(reserva);
        long id = reserva.getId();

        mockMvc.perform(delete("/api/reservas/{id}", id)
                        .header("Authorization", bearer(f.coordenadorA)))
                .andExpect(status().isForbidden());

        assertThat(reservas.findById(id).orElseThrow().getStatus()).isEqualTo("ATIVA");
    }

    @Test
    @DisplayName("admin pode criar reserva em outra unidade")
    void adminPodeCriarReservaEmOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/reservas")
                        .header("Authorization", bearer(f.admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservaJson(f.salaB.getId(), f.turmaB.getId(), f.unidadeB.getId())))
                .andExpect(status().isCreated());

        assertThat(reservas.findBySalaIdAndDataInicioLessThanEqualAndDataFimGreaterThanEqual(
                f.salaB.getId(), LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 10)))
                .isNotEmpty();
    }

    // ---------------------------------------------------------------------
    // Chaves
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("recepcao nao cria chave em sala de outra unidade")
    void recepcaoNaoCriaChaveEmSalaDeOutraUnidade() throws Exception {
        long antes = chaves.count();

        mockMvc.perform(post("/api/chaves")
                        .header("Authorization", bearer(f.recepcaoA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(chaveJson(f.salaB.getId(), f.unidadeB.getId(), "CHAVE-INVASAO")))
                .andExpect(status().isForbidden());

        assertThat(chaves.count()).isEqualTo(antes);
        assertThat(chaves.findByCodigo("CHAVE-INVASAO")).isEmpty();
    }

    @Test
    @DisplayName("recepcao nao retira chave de outra unidade")
    void recepcaoNaoRetiraChaveDeOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveB.getId())
                        .header("Authorization", bearer(f.recepcaoA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorB.getId() + "}"))
                .andExpect(status().isForbidden());

        assertThat(chaves.findById(f.chaveB.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.DISPONIVEL);
        assertThat(notificacoes.findAll()).noneMatch(n -> f.instrutorB.getId().equals(n.getParaId()));
    }

    @Test
    @DisplayName("recepcao nao devolve chave de outra unidade")
    void recepcaoNaoDevolveChaveDeOutraUnidade() throws Exception {
        Chave chave = chaves.findById(f.chaveB.getId()).orElseThrow();
        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(f.instrutorB.getId());
        chaves.saveAndFlush(chave);

        mockMvc.perform(post("/api/chaves/{id}/devolucao", f.chaveB.getId())
                        .header("Authorization", bearer(f.recepcaoA)))
                .andExpect(status().isForbidden());

        assertThat(chaves.findById(f.chaveB.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.RETIRADA);
        assertThat(notificacoes.findAll()).noneMatch(n -> f.instrutorB.getId().equals(n.getParaId()));
    }

    @Test
    @DisplayName("recepcao pode retirar chave da propria unidade para outro instrutor da unidade")
    void recepcaoPodeRetirarChaveDaPropriaUnidade() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveA.getId())
                        .header("Authorization", bearer(f.recepcaoA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorA2.getId() + "}"))
                .andExpect(status().isOk());

        Chave salva = chaves.findById(f.chaveA.getId()).orElseThrow();
        assertThat(salva.getStatus()).isEqualTo(StatusChave.RETIRADA);
        assertThat(salva.getInstrutorId()).isEqualTo(f.instrutorA2.getId());
        assertThat(notificacoes.findAll()).filteredOn(n -> f.instrutorA2.getId().equals(n.getParaId()))
                .hasSize(1);
    }

    @Test
    @DisplayName("recepcao nao atribui chave da unidade A a instrutor da unidade B")
    void recepcaoNaoAtribuiChaveAInstrutorDeOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveA.getId())
                        .header("Authorization", bearer(f.recepcaoA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorB.getId() + "}"))
                .andExpect(status().isConflict());

        assertThat(chaves.findById(f.chaveA.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.DISPONIVEL);
        assertThat(notificacoes.findAll()).noneMatch(n -> f.instrutorB.getId().equals(n.getParaId()));
    }

    @Test
    @DisplayName("instrutor nao opera chave para outro instrutor")
    void instrutorNaoOperaChaveParaOutroInstrutor() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveA.getId())
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorA2.getId() + "}"))
                .andExpect(status().isForbidden());

        assertThat(chaves.findById(f.chaveA.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.DISPONIVEL);
        assertThat(notificacoes.findAll()).noneMatch(n -> f.instrutorA2.getId().equals(n.getParaId()));
    }

    @Test
    @DisplayName("admin pode retirar chave de outra unidade")
    void adminPodeRetirarChaveDeOutraUnidade() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveB.getId())
                        .header("Authorization", bearer(f.admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorB.getId() + "}"))
                .andExpect(status().isOk());

        assertThat(chaves.findById(f.chaveB.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.RETIRADA);
        assertThat(notificacoes.findAll()).filteredOn(n -> f.instrutorB.getId().equals(n.getParaId()))
                .hasSize(1);
    }

    @Test
    @DisplayName("recepcao pode devolver chave da propria unidade")
    void recepcaoPodeDevolverChaveDaPropriaUnidade() throws Exception {
        Chave chave = chaves.findById(f.chaveA.getId()).orElseThrow();
        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(f.instrutorA.getId());
        chaves.saveAndFlush(chave);

        mockMvc.perform(post("/api/chaves/{id}/devolucao", f.chaveA.getId())
                        .header("Authorization", bearer(f.recepcaoA)))
                .andExpect(status().isOk());

        Chave salva = chaves.findById(f.chaveA.getId()).orElseThrow();
        assertThat(salva.getStatus()).isEqualTo(StatusChave.DISPONIVEL);
        assertThat(salva.getInstrutorId()).isNull();
        assertThat(notificacoes.findAll()).filteredOn(n -> f.instrutorA.getId().equals(n.getParaId()))
                .hasSize(1);
    }

    @Test
    @DisplayName("instrutor pode retirar sua propria chave")
    void instrutorPodeRetirarSuaPropriaChave() throws Exception {
        mockMvc.perform(post("/api/chaves/{id}/retirada", f.chaveA.getId())
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + f.instrutorA.getId() + "}"))
                .andExpect(status().isOk());

        Chave salva = chaves.findById(f.chaveA.getId()).orElseThrow();
        assertThat(salva.getStatus()).isEqualTo(StatusChave.RETIRADA);
        assertThat(salva.getInstrutorId()).isEqualTo(f.instrutorA.getId());
    }

    @Test
    @DisplayName("instrutor pode devolver sua propria chave")
    void instrutorPodeDevolverSuaPropriaChave() throws Exception {
        Chave chave = chaves.findById(f.chaveA.getId()).orElseThrow();
        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(f.instrutorA.getId());
        chaves.saveAndFlush(chave);

        mockMvc.perform(post("/api/chaves/{id}/devolucao", f.chaveA.getId())
                        .header("Authorization", bearer(f.instrutorA)))
                .andExpect(status().isOk());

        assertThat(chaves.findById(f.chaveA.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.DISPONIVEL);
    }

    @Test
    @DisplayName("admin pode devolver chave de outra unidade")
    void adminPodeDevolverChaveDeOutraUnidade() throws Exception {
        Chave chave = chaves.findById(f.chaveB.getId()).orElseThrow();
        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(f.instrutorB.getId());
        chaves.saveAndFlush(chave);

        mockMvc.perform(post("/api/chaves/{id}/devolucao", f.chaveB.getId())
                        .header("Authorization", bearer(f.admin)))
                .andExpect(status().isOk());

        assertThat(chaves.findById(f.chaveB.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusChave.DISPONIVEL);
        assertThat(notificacoes.findAll()).filteredOn(n -> f.instrutorB.getId().equals(n.getParaId()))
                .hasSize(1);
    }

    private String bearer(Usuario usuario) {
        return "Bearer " + jwt.gerar(usuario.getId(), usuario.getEmail(), usuario.getPerfil().json());
    }

    private Unidade unidade(long id, String nome) {
        Unidade unidade = new Unidade();
        unidade.setId(id);
        unidade.setNome(nome);
        unidade.setCep("70000-000");
        unidade.setCidade("Brasilia");
        unidade.setEndereco("Endereco de teste");
        return unidade;
    }

    private Usuario usuario(long id, String nome, Perfil perfil, long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome(nome);
        usuario.setEmail(nome + "@edu.df.senac.br");
        usuario.setSenha("Senha.Integracao.123");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Sala sala(long id, long unidadeId, String nome) {
        Sala sala = new Sala();
        sala.setId(id);
        sala.setNome(nome);
        sala.setTipo("Laboratorio");
        sala.setCapacidade(20);
        sala.setUnidadeId(unidadeId);
        sala.setTurnosDisponiveis(List.of("Matutino", "Vespertino"));
        return sala;
    }

    private Turma turma(long id, long unidadeId, long instrutorId, String codigo) {
        Turma turma = new Turma();
        turma.setId(id);
        turma.setNome("Turma " + codigo);
        turma.setCodigo(codigo);
        turma.setCurso("Curso de teste");
        turma.setTurno("Matutino");
        turma.setDataInicio(LocalDate.of(2026, 10, 1));
        turma.setDataFim(LocalDate.of(2026, 10, 30));
        turma.setInstrutorId(instrutorId);
        turma.setUnidadeId(unidadeId);
        return turma;
    }

    private Chave chave(long id, long unidadeId, long salaId, String codigo) {
        Chave chave = new Chave();
        chave.setId(id);
        chave.setCodigo(codigo);
        chave.setSalaId(salaId);
        chave.setUnidadeId(unidadeId);
        chave.setStatus(StatusChave.DISPONIVEL);
        return chave;
    }

    private conecta.demo.model.Reserva reserva(long salaId, long turmaId, long unidadeId) {
        conecta.demo.model.Reserva reserva = new conecta.demo.model.Reserva();
        reserva.setSalaId(salaId);
        reserva.setTurmaId(turmaId);
        reserva.setTurno("Matutino");
        reserva.setDiasSemana(Set.of("seg"));
        reserva.setDataInicio(LocalDate.of(2026, 10, 10));
        reserva.setDataFim(LocalDate.of(2026, 10, 10));
        reserva.setInstrutorId(f.instrutorB.getId());
        reserva.setUnidadeId(unidadeId);
        reserva.setStatus("ATIVA");
        return reserva;
    }

    private String salaJson(long unidadeId, String nome) {
        return "{\"nome\":\"" + nome + "\",\"tipo\":\"Laboratorio\",\"capacidade\":20,"
                + "\"turnosDisponiveis\":[\"Matutino\",\"Vespertino\"],\"unidadeId\":" + unidadeId + "}";
    }

    private String turmaJson(long unidadeId, long instrutorId, String nome) {
        return "{\"nome\":\"" + nome + "\",\"codigo\":\"" + nome.replace(' ', '-') + "\","
                + "\"curso\":\"Curso de teste\",\"turno\":\"Matutino\","
                + "\"dataInicio\":\"2026-10-01\",\"dataFim\":\"2026-10-30\","
                + "\"instrutorId\":" + instrutorId + ",\"unidadeId\":" + unidadeId + "}";
    }

    private String reservaJson(long salaId, long turmaId, long unidadeId) {
        return reservaJson(salaId, turmaId, unidadeId, "Matutino");
    }

    private String reservaJson(long salaId, long turmaId, long unidadeId, String turno) {
        return "{\"salaId\":" + salaId + ",\"turmaId\":" + turmaId + ",\"turno\":\"" + turno + "\","
                + "\"diasSemana\":[\"seg\"],\"dataInicio\":\"2026-10-10\","
                + "\"dataFim\":\"2026-10-10\",\"instrutorId\":" + f.instrutorB.getId()
                + ",\"unidadeId\":" + unidadeId + "}";
    }

    private String chaveJson(long salaId, long unidadeId, String codigo) {
        return "{\"codigo\":\"" + codigo + "\",\"salaId\":" + salaId
                + ",\"unidadeId\":" + unidadeId + "}";
    }

    private record Fixture(
            Unidade unidadeA,
            Unidade unidadeB,
            Usuario coordenadorA,
            Usuario recepcaoA,
            Usuario instrutorA,
            Usuario instrutorA2,
            Usuario instrutorB,
            Usuario admin,
            Sala salaA,
            Sala salaB,
            Turma turmaA,
            Turma turmaB,
            Chave chaveA,
            Chave chaveB) {
    }
}
