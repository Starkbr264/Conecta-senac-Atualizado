package conecta.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.StatusSolicitacao;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SincOperacaoRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.AudienciaNotificacao;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(conecta.demo.config.TestSecurityConfig.class)
class SincSolicitacaoNotificacaoTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private UnidadeRepository unidades;
    @Autowired private SalaRepository salas;
    @Autowired private SolicitacaoRepository solicitacoes;
    @Autowired private NotificacaoRepository notificacoes;
    @Autowired private SincOperacaoRepository operacoes;

    private final ObjectMapper mapper = new ObjectMapper();
    private final AudienciaNotificacao audiencia = new AudienciaNotificacao();

    @BeforeEach
    void limparNotificacoesForjadas() {
        notificacoes.findAll().stream()
                .filter(n -> "Forjada".equals(n.getTitulo()))
                .forEach(notificacoes::delete);
        notificacoes.flush();
    }

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void criadoPeloInstrutorGeraColetivaParaCoordenadoresDaUnidade() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(f.executor().getId(), payloadDaSolicitacao(f, f.executor().getId()))))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).hasSize(1);
        Notificacao n = unicaColetiva(f);
        assertThat(n.getParaId()).isNull();
        assertThat(n.getParaPerfil()).isEqualTo(Perfil.COORDENADOR.json());
        assertThat(n.getUnidadeId()).isEqualTo(f.unidade().getId());
        assertThat(n.isLida()).isFalse();
        assertThat(n.getCriadaEm()).isNotNull();
        assertThat(n.getTipo()).isEqualTo("solic");
        assertThat(n.getTitulo()).isEqualTo("Nova Solicitação de Sala");
        assertThat(n.getMsg()).contains(f.sala().getNome()).contains(f.executor().getNome());
        assertVisivelSomenteAoCoordenadorDaUnidade(f, n);
    }

    @Test
    void criadoComAutorDiferenteDoExecutorENegadoSemNotificacao() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(f.executor().getId(), payloadDaSolicitacao(f, f.outroInstrutor().getId()))))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void instrutorNaoCriaSolicitacaoJaRecusada() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("status", "recusada");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void instrutorNaoCriaSolicitacaoComMetadadoDecisorioVazio() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("motivoStatus", "");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void instrutorNaoAlteraCamposDecisoriosViaSync() throws Exception {
        assertInstrutorRejeitaCampoDecisorio("status", "recusada");
        assertInstrutorRejeitaCampoDecisorio("resposta", "Resposta indevida");
        assertInstrutorRejeitaCampoDecisorio("respondidaEm", "2027-01-10T12:00:00Z");
        assertInstrutorRejeitaCampoDecisorio("origemStatus", "INSTRUTOR");
        assertInstrutorRejeitaCampoDecisorio("motivoStatus", "Motivo indevido");
    }

    @Test
    void instrutorPodeReenviarCamposDecisoriosInalteradosOuNulos() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put("resposta", null);
        item.put("respondidaEm", null);
        item.put("origemStatus", null);
        item.put("motivoStatus", null);

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isOk());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getStatus()).isEqualTo(StatusSolicitacao.PENDENTE);
        assertThat(preservada.getResposta()).isNull();
        assertThat(preservada.getRespondidaEm()).isNull();
        assertThat(preservada.getOrigemStatus()).isNull();
        assertThat(preservada.getMotivoStatus()).isNull();
    }

    @Test
    void instrutorNaoMisturaAlteracaoLegitimaComDecisaoNaoAutorizada() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put("motivo", "Motivo legitimo");
        item.put("status", "recusada");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getMotivo()).isEqualTo("Original");
        assertThat(preservada.getStatus()).isEqualTo(StatusSolicitacao.PENDENTE);
    }

    @Test
    void instrutorNaoLimpaCamposDecisoriosQuandoPayloadNaoOsInforma() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        existente.setStatus(StatusSolicitacao.APROVADA);
        existente.setResposta("Resposta original");
        existente.setRespondidaEm(java.time.Instant.parse("2027-01-10T12:00:00Z"));
        existente.setOrigemStatus("COORDENADOR");
        existente.setMotivoStatus("Motivo original");
        solicitacoes.saveAndFlush(existente);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.remove("status");
        item.remove("resposta");
        item.remove("respondidaEm");
        item.remove("origemStatus");
        item.remove("motivoStatus");
        item.put("motivo", "Alteracao nao decisoria");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isOk());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getMotivo()).isEqualTo("Alteracao nao decisoria");
        assertThat(preservada.getStatus()).isEqualTo(StatusSolicitacao.APROVADA);
        assertThat(preservada.getResposta()).isEqualTo("Resposta original");
        assertThat(preservada.getRespondidaEm()).isEqualTo(java.time.Instant.parse("2027-01-10T12:00:00Z"));
        assertThat(preservada.getOrigemStatus()).isEqualTo("COORDENADOR");
        assertThat(preservada.getMotivoStatus()).isEqualTo("Motivo original");
    }

    @Test
    void coordenadorMantemRecusaLegadaViaSync() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.coordenador());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put("status", "recusada");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.coordenador().getId(), item)))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getStatus())
                .isEqualTo(StatusSolicitacao.RECUSADA);
    }

    @Test
    void coordenadorNaoAtualizaSolicitacaoDeOutraUnidade() throws Exception {
        Fixture f = fixture();
        Sala salaOutra = sala(988_800L + f.base(), f.outraUnidade().getId());
        Usuario instrutorOutra = usuario(984_900L + f.base(), Perfil.INSTRUTOR, f.outraUnidade().getId());
        usuarios.saveAndFlush(instrutorOutra);
        Solicitacao existente = solicitacao(
                989_300L + f.base(), salaOutra.getId(), instrutorOutra.getId(),
                f.outraUnidade().getId(), "Outra unidade");
        autenticar(f.coordenador());
        Map<String, Object> item = payloadDaSolicitacao(f, instrutorOutra.getId());
        item.put("id", existente.getId());
        item.put("salaId", salaOutra.getId());
        item.put("unidadeId", f.outraUnidade().getId());
        item.put("motivo", "Tentativa coordenador");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.coordenador().getId(), item)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getMotivo())
                .isEqualTo("Outra unidade");
    }

    @Test
    void criadoPorInstrutorDeOutraUnidadeNaoGeraColetiva() throws Exception {
        Fixture f = fixture();
        Unidade outra = unidade(985_100L + f.base(), "Outra unidade sem unidade " + f.base());
        Usuario instrutorOutra = usuario(984_100L + f.base(), Perfil.INSTRUTOR, outra.getId());
        usuarios.saveAndFlush(instrutorOutra);
        autenticar(instrutorOutra);

        // O schema exige unidade_id nao nulo; o caso de executor sem unidade
        // na emissao e coberto em SolicitacaoServiceTest.autoria.
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(instrutorOutra.getId(), payloadDaSolicitacao(f, instrutorOutra.getId()))))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void criadoEmOutraUnidadeNaoGeraColetiva() throws Exception {
        Fixture f = fixture();
        Unidade outra = unidade(985_100L + f.base(), "Outra unidade " + f.base());
        Sala salaOutra = sala(985_200L + f.base(), outra.getId());
        Usuario outro = usuario(985_300L + f.base(), Perfil.INSTRUTOR, outra.getId());
        usuarios.saveAndFlush(outro);
        autenticar(outro);
        Map<String, Object> item = payloadDaSolicitacao(f, outro.getId());
        item.put("salaId", salaOutra.getId());
        item.put("unidadeId", outra.getId());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(outro.getId(), item)))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findByUnidadeId(outra.getId())).hasSize(1);
        assertThat(coletivas(f)).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> outra.getId().equals(n.getUnidadeId())
                && "Nova Solicitação de Sala".equals(n.getTitulo())).hasSize(1);
    }

    @Test
    void alteracaoExistenteNaoGeraNovaColetiva() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put("motivo", "Motivo alterado no reenvio");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isOk());

        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void instrutorNaoAtualizaSolicitacaoDeOutroInstrutorDaMesmaUnidade() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        existente.setInstrutorId(f.outroInstrutor().getId());
        solicitacoes.saveAndFlush(existente);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.outroInstrutor().getId());
        item.put("id", existente.getId());
        item.put("motivo", "Tentativa de alteracao");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getInstrutorId()).isEqualTo(f.outroInstrutor().getId());
        assertThat(preservada.getMotivo()).isEqualTo("Original");
    }

    @Test
    void instrutorNaoPodeAlterarInstrutorDaPropriaSolicitacao() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.outroInstrutor().getId());
        item.put("id", existente.getId());
        item.put("motivo", "Transferencia indevida");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getInstrutorId()).isEqualTo(f.executor().getId());
        assertThat(preservada.getMotivo()).isEqualTo("Original");
    }

    @Test
    void coordenadorAtualizaSolicitacaoDaPropriaUnidade() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.coordenador());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put("motivo", "Atualizada pelo coordenador");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.coordenador().getId(), item)))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getMotivo())
                .isEqualTo("Atualizada pelo coordenador");
    }

    @Test
    void instrutorNaoRemoveSolicitacaoDeOutroInstrutorDaMesmaUnidade() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        existente.setInstrutorId(f.outroInstrutor().getId());
        solicitacoes.saveAndFlush(existente);
        autenticar(f.executor());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "solicitacao-remocao-" + System.nanoTime());
        payload.put("userId", f.executor().getId());
        payload.put("remocoes", Map.of("solicitacoes", List.of(existente.getId())));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.existsById(existente.getId())).isTrue();
    }

    @Test
    void instrutorPodeRemoverSolicitacaoPropria() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "solicitacao-remocao-propria-" + System.nanoTime());
        payload.put("userId", f.executor().getId());
        payload.put("remocoes", Map.of("solicitacoes", List.of(existente.getId())));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk());

        assertThat(solicitacoes.existsById(existente.getId())).isFalse();
    }

    @Test
    void instrutorNaoRemoveSolicitacaoDeOutraUnidade() throws Exception {
        Fixture f = fixture();
        Sala salaOutra = sala(988_600L + f.base(), f.outraUnidade().getId());
        Usuario instrutorOutra = usuario(984_600L + f.base(), Perfil.INSTRUTOR, f.outraUnidade().getId());
        usuarios.saveAndFlush(instrutorOutra);
        Solicitacao existente = solicitacao(
                989_100L + f.base(), salaOutra.getId(), instrutorOutra.getId(),
                f.outraUnidade().getId(), "Outra unidade");
        autenticar(f.executor());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "solicitacao-remocao-outra-unidade-" + System.nanoTime());
        payload.put("userId", f.executor().getId());
        payload.put("remocoes", Map.of("solicitacoes", List.of(existente.getId())));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.existsById(existente.getId())).isTrue();
    }

    @Test
    void recepcaoNaoSincronizaSolicitacoes() throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.recepcao());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.recepcao().getId(), item)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getMotivo())
                .isEqualTo("Original");
    }

    @Test
    void adminAtualizaSolicitacaoDeOutraUnidade() throws Exception {
        Fixture f = fixture();
        Sala salaOutra = sala(988_700L + f.base(), f.outraUnidade().getId());
        Usuario instrutorOutra = usuario(984_700L + f.base(), Perfil.INSTRUTOR, f.outraUnidade().getId());
        Usuario admin = usuario(984_800L + f.base(), Perfil.ADMIN, f.unidade().getId());
        usuarios.saveAllAndFlush(List.of(instrutorOutra, admin));
        Solicitacao existente = solicitacao(
                989_200L + f.base(), salaOutra.getId(), instrutorOutra.getId(),
                f.outraUnidade().getId(), "Original admin");
        autenticar(admin);
        Map<String, Object> item = payloadDaSolicitacao(f, instrutorOutra.getId());
        item.put("id", existente.getId());
        item.put("salaId", salaOutra.getId());
        item.put("unidadeId", f.outraUnidade().getId());
        item.put("motivo", "Atualizada pelo admin");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(admin.getId(), item)))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getMotivo())
                .isEqualTo("Atualizada pelo admin");
    }

    @Test
    void instrutorNaoAtualizaSolicitacaoDeOutraUnidade() throws Exception {
        Fixture f = fixture();
        Sala salaOutra = sala(988_500L + f.base(), f.outraUnidade().getId());
        Usuario instrutorOutra = usuario(984_500L + f.base(), Perfil.INSTRUTOR, f.outraUnidade().getId());
        usuarios.saveAndFlush(instrutorOutra);
        Solicitacao existente = new Solicitacao();
        existente.setId(989_000L + f.base());
        existente.setSalaId(salaOutra.getId());
        existente.setInstrutorId(instrutorOutra.getId());
        existente.setUnidadeId(f.outraUnidade().getId());
        existente.setData(LocalDate.of(2027, 1, 10));
        existente.setDataInicio(LocalDate.of(2027, 1, 10));
        existente.setDataFim(LocalDate.of(2027, 1, 10));
        existente.setTurnos(Set.of("Matutino"));
        existente.setDiasSemana(Set.of("SEG"));
        existente.setStatus(StatusSolicitacao.PENDENTE);
        existente.setMotivo("Outra unidade");
        solicitacoes.saveAndFlush(existente);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findById(existente.getId()).orElseThrow().getMotivo())
                .isEqualTo("Outra unidade");
    }

    @Test
    void repeticaoIdempotenteNaoDuplicaColetiva() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        String payload = payloadCriadoComOperacao("repeticao-" + System.nanoTime(),
                f.executor().getId(), payloadDaSolicitacao(f, f.executor().getId()));

        mockMvc.perform(post("/api/sinc").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sinc").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).hasSize(1);
        assertThat(coletivas(f)).hasSize(1);
    }

    @Test
    void payloadForjadoNaoSubstituiColetivaDoBackend() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        String operacaoId = "solicitacao-forjada-" + System.nanoTime();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("criados", Map.of(
                "solicitacoes", List.of(payloadDaSolicitacao(f, f.executor().getId())),
                "notificacoes", List.of(Map.of(
                        "id", -991,
                        "tipo", "solic",
                        "titulo", "Forjada",
                        "msg", "O cliente tentou forjar a notificacao.",
                        "paraPerfil", "recepcao",
                        "paraId", f.executor().getId(),
                        "unidadeId", f.unidade().getId(),
                        "lida", false))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> "Forjada".equals(n.getTitulo())).isEmpty();
        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    @Test
    void falhaPosteriorNoLoteFazRollbackDaSolicitacaoENotificacao() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        Map<String, Object> invalida = payloadDaSolicitacao(f, f.executor().getId());
        invalida.put("salaId", 999999L);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "solicitacao-rollback-" + System.nanoTime());
        payload.put("userId", f.executor().getId());
        payload.put("criados", Map.of("solicitacoes", List.of(
                payloadDaSolicitacao(f, f.executor().getId()), invalida)));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isConflict());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(coletivas(f)).isEmpty();
    }

    @Test
    void criadoPeloAdminNaoEmiteColetivaNestaEntrega() throws Exception {
        Fixture f = fixture();
        Usuario admin = usuarios.findById(1L).orElseGet(() -> {
            Usuario u = usuario(1L, Perfil.ADMIN, f.unidade().getId());
            u.setId(1L);
            return usuarios.saveAndFlush(u);
        });
        if (admin.getPerfil() != Perfil.ADMIN) {
            admin.setPerfil(Perfil.ADMIN);
            usuarios.saveAndFlush(admin);
        }
        autenticar(admin);

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriado(admin.getId(), payloadDaSolicitacao(f, f.executor().getId()))))
                .andExpect(status().isOk());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).hasSize(1);
        assertThat(coletivas(f)).isEmpty();
    }

    private void assertVisivelSomenteAoCoordenadorDaUnidade(Fixture f, Notificacao n) {
        assertThat(audiencia.visivelPara(n, f.coordenador())).isTrue();
        assertThat(audiencia.visivelPara(n, f.executor())).isFalse();
        assertThat(audiencia.visivelPara(n, f.outroInstrutor())).isFalse();
        assertThat(audiencia.visivelPara(n, f.recepcao())).isFalse();
        assertThat(audiencia.visivelPara(n, f.coordenadorOutraUnidade())).isFalse();
    }

    private Notificacao unicaColetiva(Fixture f) {
        List<Notificacao> resultado = coletivas(f);
        assertThat(resultado).hasSize(1);
        return resultado.get(0);
    }

    private List<Notificacao> coletivas(Fixture f) {
        return notificacoes.findAll().stream()
                .filter(n -> f.unidade().getId().equals(n.getUnidadeId()))
                .filter(n -> "Nova Solicitação de Sala".equals(n.getTitulo()))
                .toList();
    }

    private String payloadCriado(Long userId, Map<String, Object> item) throws Exception {
        return payloadCriadoComOperacao("solicitacao-" + System.nanoTime(), userId, item);
    }

    private String payloadCriadoComOperacao(String operacaoId, Long userId, Map<String, Object> item) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", userId);
        payload.put("criados", Map.of("solicitacoes", List.of(item)));
        return mapper.writeValueAsString(payload);
    }

    private String payloadAlteracao(Long userId, Map<String, Object> item) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "solicitacao-alt-" + System.nanoTime());
        payload.put("userId", userId);
        payload.put("alteracoes", Map.of("solicitacoes", List.of(item)));
        return mapper.writeValueAsString(payload);
    }

    private void assertInstrutorRejeitaCampoDecisorio(String campo, Object valor) throws Exception {
        Fixture f = fixture();
        Solicitacao existente = solicitacaoPersistida(f);
        autenticar(f.executor());
        Map<String, Object> item = payloadDaSolicitacao(f, f.executor().getId());
        item.put("id", existente.getId());
        item.put(campo, valor);

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.executor().getId(), item)))
                .andExpect(status().isForbidden());

        Solicitacao preservada = solicitacoes.findById(existente.getId()).orElseThrow();
        assertThat(preservada.getStatus()).isEqualTo(StatusSolicitacao.PENDENTE);
        assertThat(preservada.getMotivo()).isEqualTo("Original");
        assertThat(coletivas(f)).isEmpty();
    }

    private Map<String, Object> payloadDaSolicitacao(Fixture f, Long instrutorId) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", -7001);
        item.put("salaId", f.sala().getId());
        item.put("instrutorId", instrutorId);
        item.put("unidadeId", f.unidade().getId());
        item.put("data", "2027-01-10");
        item.put("dataInicio", "2027-01-10");
        item.put("dataFim", "2027-01-10");
        item.put("turnos", List.of("Matutino"));
        item.put("diasSemana", List.of("SEG"));
        item.put("status", "pendente");
        item.put("motivo", "Aula pratica");
        return item;
    }

    private Solicitacao solicitacaoPersistida(Fixture f) {
        return solicitacao(
                solicitacoes.findAll().stream().mapToLong(Solicitacao::getId).max().orElse(0L) + 1,
                f.sala().getId(), f.executor().getId(), f.unidade().getId(), "Original");
    }

    private Solicitacao solicitacao(long id, Long salaId, Long instrutorId, Long unidadeId, String motivo) {
        Solicitacao s = new Solicitacao();
        s.setId(id);
        s.setSalaId(salaId);
        s.setInstrutorId(instrutorId);
        s.setUnidadeId(unidadeId);
        s.setData(LocalDate.of(2027, 1, 10));
        s.setDataInicio(LocalDate.of(2027, 1, 10));
        s.setDataFim(LocalDate.of(2027, 1, 10));
        s.setTurnos(Set.of("Matutino"));
        s.setDiasSemana(Set.of("SEG"));
        s.setStatus(StatusSolicitacao.PENDENTE);
        s.setMotivo(motivo);
        return solicitacoes.saveAndFlush(s);
    }

    private void autenticar(Usuario usuario) {
        var autenticacao = new TestingAuthenticationToken(
                usuario.getEmail(), "n/a", "ROLE_" + usuario.getPerfil().name());
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Fixture fixture() {
        long base = Math.abs(System.nanoTime() % 1_000_000);
        Unidade unidade = unidade(986_000L + base, "Unidade solicitacao " + base);
        Unidade outraUnidade = unidade(987_000L + base, "Outra unidade solicitacao " + base);
        Sala sala = sala(988_000L + base, unidade.getId());
        Usuario executor = usuario(984_000L + base, Perfil.INSTRUTOR, unidade.getId());
        Usuario outroInstrutor = usuario(984_100L + base, Perfil.INSTRUTOR, unidade.getId());
        Usuario recepcao = usuario(984_200L + base, Perfil.RECEPCAO, unidade.getId());
        Usuario coordenador = usuario(984_300L + base, Perfil.COORDENADOR, unidade.getId());
        Usuario coordenadorOutra = usuario(984_400L + base, Perfil.COORDENADOR, outraUnidade.getId());
        usuarios.saveAllAndFlush(List.of(executor, outroInstrutor, recepcao, coordenador, coordenadorOutra));
        return new Fixture(base, unidade, outraUnidade, sala, executor, outroInstrutor, recepcao, coordenador, coordenadorOutra);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("solicitacaonotif." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Unidade unidade(Long id, String nome) {
        Unidade unidade = new Unidade();
        unidade.setId(id);
        unidade.setNome(nome);
        unidade.setCep("70000-000");
        unidade.setCidade("Brasilia/DF");
        unidade.setEndereco("SCS Q.1");
        return unidades.saveAndFlush(unidade);
    }

    private Sala sala(Long id, Long unidadeId) {
        Sala sala = new Sala();
        sala.setId(id);
        sala.setNome("Sala solicitacao " + id);
        sala.setTipo("Sala");
        sala.setCapacidade(20);
        sala.setUnidadeId(unidadeId);
        sala.setTurnosDisponiveis(List.of("Matutino"));
        sala.setTurnos(List.of("Matutino"));
        return salas.saveAndFlush(sala);
    }

    private record Fixture(long base, Unidade unidade, Unidade outraUnidade, Sala sala,
                           Usuario executor, Usuario outroInstrutor, Usuario recepcao,
                           Usuario coordenador, Usuario coordenadorOutraUnidade) {}
}
