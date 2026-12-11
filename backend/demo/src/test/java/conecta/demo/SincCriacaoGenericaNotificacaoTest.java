package conecta.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import conecta.demo.model.Chave;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.SincOperacao;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SincOperacaoRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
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
class SincCriacaoGenericaNotificacaoTest {
    private static final Instant PEGADA_EM = Instant.parse("2026-01-01T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private UnidadeRepository unidades;
    @Autowired private SalaRepository salas;
    @Autowired private ChaveRepository chaves;
    @Autowired private NotificacaoRepository notificacoes;
    @Autowired private SolicitacaoRepository solicitacoes;
    @Autowired private SincOperacaoRepository operacoes;
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void criacaoGenericaEhNegadaParaTodosOsPerfis() throws Exception {
        for (Perfil perfil : List.of(Perfil.ADMIN, Perfil.COORDENADOR, Perfil.INSTRUTOR, Perfil.RECEPCAO)) {
            Fixture f = fixture(perfil);
            autenticar(f.executor());
            String operacaoId = "generica-perfil-" + perfil.name().toLowerCase() + "-" + f.sufixo();

            mockMvc.perform(post("/api/sinc")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payloadCriacaoGenerica(operacaoId, f.executor().getId(), -990L - perfil.ordinal(),
                                    f.executor().getId(), perfil.json(), f.unidade().getId())))
                    .andExpect(status().isForbidden());

            assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo()) && f.executor().getId().equals(n.getParaId())).isEmpty();
            assertThat(operacoes.findById(operacaoId)).isEmpty();
        }
    }

    @Test
    void notificacaoGenericaIsoladaEhNegadaSemPersistencia() throws Exception {
        Fixture f = fixture(Perfil.INSTRUTOR);
        autenticar(f.executor());
        String operacaoId = "generica-isolada-" + f.sufixo();

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriacaoGenerica(operacaoId, f.executor().getId(), -991L,
                                f.executor().getId(), f.executor().getPerfil().json(), f.unidade().getId())))
                .andExpect(status().isForbidden());

        assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo()) && f.executor().getId().equals(n.getParaId())).isEmpty();
        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    @Test
    void listaVaziaDeNotificacoesNaoBloqueiaOperacaoLegitima() throws Exception {
        Fixture f = fixture(Perfil.ADMIN);
        autenticar(f.executor());
        long salaId = 900_000L + f.base();
        long antesGenericas = notificacoes.findAll().stream().filter(n -> "Generica RED".equals(n.getTitulo())).count();
        String operacaoId = "notificacoes-vazias-" + f.sufixo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("criados", Map.of(
                "salas", List.of(payloadDaSalaNova(salaId, f.unidade().getId(), "Sala vazia " + f.sufixo())),
                "notificacoes", List.of()));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk());

        assertThat(salas.findAll()).filteredOn(s -> ("Sala vazia " + f.sufixo()).equals(s.getNome())).hasSize(1);
        assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo())).hasSize((int) antesGenericas);
        assertThat(operacoes.findById(operacaoId)).isPresent();
    }

    @Test
    void propriedadeNotificacoesAusenteNaoBloqueiaOperacaoLegitima() throws Exception {
        Fixture f = fixture(Perfil.ADMIN);
        autenticar(f.executor());
        long salaId = 901_000L + f.base();
        String operacaoId = "notificacoes-ausentes-" + f.sufixo();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("criados", Map.of("salas", List.of(payloadDaSalaNova(salaId, f.unidade().getId(), "Sala ausente " + f.sufixo()))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isOk());

        assertThat(salas.findAll()).filteredOn(s -> ("Sala ausente " + f.sufixo()).equals(s.getNome())).hasSize(1);
        assertThat(operacoes.findById(operacaoId)).isPresent();
    }

    @Test
    void loteMistoComChaveFazRollbackIntegral() throws Exception {
        Fixture f = fixture(Perfil.RECEPCAO);
        Usuario responsavel = usuario(982_100L + f.base(), Perfil.INSTRUTOR, f.unidade().getId());
        usuarios.saveAndFlush(responsavel);
        Chave chave = chave(983_000L + f.base(), f.unidade().getId(), f.sala().getId(), false, null);
        autenticar(f.executor());
        String operacaoId = "chave-mista-" + f.sufixo();

        Map<String, Object> alteracao = payloadDaChave(chave, StatusChave.RETIRADA, responsavel.getId(), PEGADA_EM);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("alteracoes", Map.of("chaves", List.of(alteracao)));
        payload.put("criados", Map.of("notificacoes", List.of(notificacaoGenerica(-991L, f.executor(), f.unidade().getId()))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        assertThat(chaves.findById(chave.getId())).hasValueSatisfying(c -> {
            assertThat(c.getStatus()).isEqualTo(StatusChave.DISPONIVEL);
            assertThat(c.getInstrutorId()).isNull();
            assertThat(c.getPegaEm()).isNull();
        });
        assertThat(notificacoes.findAll()).filteredOn(n -> responsavel.getId().equals(n.getParaId())).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo()) && f.executor().getId().equals(n.getParaId())).isEmpty();
        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    @Test
    void loteMistoComSolicitacaoFazRollbackIntegral() throws Exception {
        Fixture f = fixture(Perfil.INSTRUTOR);
        Usuario coordenador = usuario(984_300L + f.base(), Perfil.COORDENADOR, f.unidade().getId());
        usuarios.saveAndFlush(coordenador);
        autenticar(f.executor());
        String operacaoId = "solicitacao-mista-" + f.sufixo();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("criados", Map.of(
                "solicitacoes", List.of(payloadDaSolicitacao(f)),
                "notificacoes", List.of(notificacaoGenerica(-991L, f.executor(), f.unidade().getId()))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        assertThat(solicitacoes.findByUnidadeId(f.unidade().getId())).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> "Nova Solicitação de Sala".equals(n.getTitulo())).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo()) && f.executor().getId().equals(n.getParaId())).isEmpty();
        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    @Test
    void replayDeOperacaoJaConcluidaNaoReexecutaNemDuplica() throws Exception {
        Fixture f = fixture(Perfil.ADMIN);
        autenticar(f.executor());
        String operacaoId = "replay-concluido-" + f.sufixo();
        long salaId = 902_000L + f.base();
        String nome = "Sala replay " + f.sufixo();
        String payload = payloadCriacaoSala(operacaoId, f.executor().getId(), salaId, f.unidade().getId(), nome);

        mockMvc.perform(post("/api/sinc").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sinc").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        assertThat(salas.findAll()).filteredOn(s -> nome.equals(s.getNome())).hasSize(1);
        assertThat(operacoes.findById(operacaoId)).isPresent();
    }

    @Test
    void replayAntigoConcluidoComNotificacaoGenericaRetornaRespostaSemReexecutar() throws Exception {
        Fixture f = fixture(Perfil.RECEPCAO);
        autenticar(f.executor());
        String operacaoId = "replay-antigo-generica-" + f.sufixo();
        long notifId = 777_000L + f.base();
        Notificacao antiga = new Notificacao();
        antiga.setId(notifId);
        antiga.setTipo("info");
        antiga.setTitulo("Generica RED");
        antiga.setMsg("Criacao generica nao deve ser aceita");
        antiga.setParaId(f.executor().getId());
        antiga.setParaPerfil(f.executor().getPerfil().json());
        antiga.setUnidadeId(f.unidade().getId());
        antiga.setLida(false);
        antiga.setCriadaEm(Instant.parse("2026-01-01T12:00:00Z"));
        notificacoes.saveAndFlush(antiga);

        String resposta = "{\"ok\":true,\"idsNovos\":{\"notificacoes\":{\"-991\":" + notifId + "}},\"banco\":{}}";
        operacoes.saveAndFlush(new SincOperacao(operacaoId, f.executor().getId(), resposta));

        long antes = notificacoes.count();
        long antesGenericas = notificacoes.findAll().stream().filter(n -> "Generica RED".equals(n.getTitulo())).count();

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriacaoGenerica(operacaoId, f.executor().getId(), -991L,
                                f.executor().getId(), f.executor().getPerfil().json(), f.unidade().getId())))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEqualTo(resposta));

        assertThat(notificacoes.count()).isEqualTo(antes);
        assertThat(notificacoes.findAll()).filteredOn(n -> "Generica RED".equals(n.getTitulo())).hasSize((int) antesGenericas);
        assertThat(notificacoes.findById(notifId)).isPresent();
        assertThat(operacoes.findById(operacaoId)).hasValueSatisfying(op -> assertThat(op.getRespostaJson()).isEqualTo(resposta));
    }

    @Test
    void rejeicaoNaoRegistraSucessoEReenvioCorrigidoProcessa() throws Exception {
        Fixture f = fixture(Perfil.ADMIN);
        autenticar(f.executor());
        String operacaoId = "rejeitada-depois-corrigida-" + f.sufixo();
        long salaId = 903_000L + f.base();
        String nome = "Sala corrigida " + f.sufixo();

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriacaoGenerica(operacaoId, f.executor().getId(), -991L,
                                f.executor().getId(), f.executor().getPerfil().json(), f.unidade().getId())))
                .andExpect(status().isForbidden());
        assertThat(operacoes.findById(operacaoId)).isEmpty();

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadCriacaoSala(operacaoId, f.executor().getId(), salaId, f.unidade().getId(), nome)))
                .andExpect(status().isOk());

        assertThat(salas.findAll()).filteredOn(s -> nome.equals(s.getNome())).hasSize(1);
        assertThat(operacoes.findById(operacaoId)).isPresent();
    }

    @Test
    void alteracaoNotificacaoInexistenteContinua404() throws Exception {
        Fixture f = fixture(Perfil.INSTRUTOR);
        autenticar(f.executor());
        long inexistente = 999_999_000L + f.base();
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", inexistente);
        item.put("tipo", "info");
        item.put("titulo", "Inexistente");
        item.put("msg", "Nao deve criar");
        item.put("paraPerfil", f.executor().getPerfil().json());
        item.put("paraId", f.executor().getId());
        item.put("unidadeId", f.unidade().getId());
        item.put("lida", true);
        item.put("criadaEm", "2026-01-01T12:00:00Z");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "notificacao-inexistente-" + f.sufixo());
        payload.put("userId", f.executor().getId());
        payload.put("alteracoes", Map.of("notificacoes", List.of(item)));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound());

        assertThat(notificacoes.findById(inexistente)).isEmpty();
    }

    private String payloadCriacaoGenerica(String operacaoId, Long userId, Long notifId,
                                          Long paraId, String paraPerfil, Long unidadeId) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", userId);
        payload.put("criados", Map.of("notificacoes", List.of(
                notificacaoGenerica(notifId, paraId, paraPerfil, unidadeId))));
        return mapper.writeValueAsString(payload);
    }

    private Map<String, Object> notificacaoGenerica(Long notifId, Usuario executor, Long unidadeId) {
        return notificacaoGenerica(notifId, executor.getId(), executor.getPerfil().json(), unidadeId);
    }

    private Map<String, Object> notificacaoGenerica(Long notifId, Long paraId, String paraPerfil, Long unidadeId) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("id", notifId);
        n.put("tipo", "info");
        n.put("titulo", "Generica RED");
        n.put("msg", "Criacao generica nao deve ser aceita");
        n.put("paraId", paraId);
        n.put("paraPerfil", paraPerfil);
        n.put("unidadeId", unidadeId);
        n.put("lida", false);
        n.put("criadaEm", "2026-01-01T12:00:00Z");
        return n;
    }

    private String payloadCriacaoSala(String operacaoId, Long userId, long salaId, Long unidadeId, String nome) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", userId);
        payload.put("criados", Map.of("salas", List.of(payloadDaSalaNova(salaId, unidadeId, nome))));
        return mapper.writeValueAsString(payload);
    }

    private Map<String, Object> payloadDaSalaNova(long id, Long unidadeId, String nome) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("nome", nome);
        item.put("tipo", "Sala");
        item.put("capacidade", 20);
        item.put("unidadeId", unidadeId);
        item.put("turnosDisponiveis", List.of("Matutino"));
        item.put("ativa", true);
        return item;
    }

    private Map<String, Object> payloadDaChave(Chave c, StatusChave status, Long instrutorId, Instant pegaEm) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", c.getId());
        item.put("codigo", c.getCodigo());
        item.put("salaId", c.getSalaId());
        item.put("andar", c.getAndar());
        item.put("status", status.json());
        item.put("instrutorId", instrutorId);
        item.put("pegaEm", pegaEm == null ? null : pegaEm.toString());
        item.put("unidadeId", c.getUnidadeId());
        return item;
    }

    private Map<String, Object> payloadDaSolicitacao(Fixture f) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", -7001);
        item.put("salaId", f.sala().getId());
        item.put("instrutorId", f.executor().getId());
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

    private void autenticar(Usuario usuario) {
        var autenticacao = new TestingAuthenticationToken(
                usuario.getEmail(), "n/a", "ROLE_" + usuario.getPerfil().name());
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Fixture fixture(Perfil perfil) {
        long base = Math.abs(System.nanoTime() % 1_000_000);
        Unidade unidade = unidade(970_000L + base, "Unidade generica " + base);
        Sala sala = sala(971_000L + base, unidade.getId(), "Sala generica " + base);
        Usuario executor = usuario(972_000L + base, perfil, unidade.getId());
        usuarios.saveAndFlush(executor);
        return new Fixture(base, String.valueOf(System.nanoTime()), unidade, sala, executor);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("generica." + id + "@senac.test");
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

    private Sala sala(Long id, Long unidadeId, String nome) {
        Sala sala = new Sala();
        sala.setId(id);
        sala.setNome(nome);
        sala.setTipo("Sala");
        sala.setCapacidade(20);
        sala.setUnidadeId(unidadeId);
        sala.setTurnosDisponiveis(List.of("Matutino"));
        sala.setTurnos(List.of("Matutino"));
        sala.setAtiva(true);
        return salas.saveAndFlush(sala);
    }

    private Chave chave(Long id, Long unidadeId, Long salaId, boolean retirada, Long instrutorId) {
        Chave chave = new Chave();
        chave.setId(id);
        chave.setCodigo("CH-GEN-" + id);
        chave.setSalaId(salaId);
        chave.setAndar("Terreo");
        chave.setUnidadeId(unidadeId);
        chave.setStatus(retirada ? StatusChave.RETIRADA : StatusChave.DISPONIVEL);
        chave.setInstrutorId(instrutorId);
        chave.setPegaEm(retirada ? PEGADA_EM : null);
        return chaves.saveAndFlush(chave);
    }

    private record Fixture(long base, String sufixo, Unidade unidade, Sala sala, Usuario executor) {}
}
