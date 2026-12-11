package conecta.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import conecta.demo.model.Chave;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SincOperacaoRepository;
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
class SincChaveNotificacaoTest {
    private static final Instant PEGADA_EM = Instant.parse("2026-01-01T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private UnidadeRepository unidades;
    @Autowired private SalaRepository salas;
    @Autowired private ChaveRepository chaves;
    @Autowired private NotificacaoRepository notificacoes;
    @Autowired private SincOperacaoRepository operacoes;
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void atribuicaoGeraNotificacaoPessoalDoResponsavel() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f, chaveRetirada(f))))
                .andExpect(status().isOk());

        Notificacao n = unicaNotificacao(f);
        assertThat(n.getParaId()).isEqualTo(f.responsavel().getId());
        assertThat(n.getParaPerfil()).isEqualTo(f.responsavel().getPerfil().json());
        assertThat(n.getUnidadeId()).isEqualTo(f.chave().getUnidadeId());
        assertThat(n.isLida()).isFalse();
        assertThat(n.getCriadaEm()).isNotNull();
        assertThat(n.getTipo()).isEqualTo("chave");
        assertThat(n.getTitulo()).contains(f.sala().getNome());
    }

    @Test
    void devolucaoGeraNotificacaoAoResponsavelAnterior() throws Exception {
        Fixture f = fixtureRetirada();
        autenticar(f.executor());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f, chaveDisponivel(f))))
                .andExpect(status().isOk());

        Notificacao n = unicaNotificacao(f);
        assertThat(n.getParaId()).isEqualTo(f.responsavel().getId());
        assertThat(n.getParaPerfil()).isEqualTo(f.responsavel().getPerfil().json());
        assertThat(n.getUnidadeId()).isEqualTo(f.chave().getUnidadeId());
        assertThat(n.isLida()).isFalse();
        assertThat(n.getTitulo()).contains(f.sala().getNome());
    }

    @Test
    void payloadIdenticoDeAtribuicaoNaoDuplicaNotificacao() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        String payload = payloadAlteracao(f, chaveRetirada(f));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        assertThat(notificacoes.findAll().stream()
                .filter(n -> f.responsavel().getId().equals(n.getParaId())).toList()).hasSize(1);
    }

    @Test
    void payloadIdenticoDeDevolucaoNaoDuplicaNotificacao() throws Exception {
        Fixture f = fixtureRetirada();
        autenticar(f.executor());
        String payload = payloadAlteracao(f, chaveDisponivel(f));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());

        assertThat(notificacoes.findAll().stream()
                .filter(n -> f.responsavel().getId().equals(n.getParaId())).toList()).hasSize(1);
    }

    @Test
    void alteracaoSemNovaTransicaoNaoGeraNotificacao() throws Exception {
        Fixture f = fixtureRetirada();
        autenticar(f.executor());
        Map<String, Object> item = payloadDaChave(fNow(f.chave()));
        item.put("andar", "2o Andar");

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadComAlteracao(f.executor().getId(), item)))
                .andExpect(status().isOk());

        assertThat(notificacoesPorDestinatario(f)).isEmpty();
    }

    @Test
    void chaveJaDisponivelNaoGeraNotificacaoDeDevolucao() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f, chaveDisponivel(f))))
                .andExpect(status().isOk());

        assertThat(notificacoesPorDestinatario(f)).isEmpty();
    }

    @Test
    void transferenciaEntreResponsaveisNaoGeraNotificacao() throws Exception {
        Fixture f = fixtureRetirada();
        autenticar(f.executor());
        Chave transferida = copia(f.chave());
        transferida.setInstrutorId(f.novoResponsavel().getId());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f, transferida)))
                .andExpect(status().isOk());

        assertThat(notificacoesPorDestinatario(f)).isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> f.novoResponsavel().getId().equals(n.getParaId()))
                .isEmpty();
    }

    @Test
    void payloadDeNotificacaoForjadoNaoSubstituiNotificacaoGeradaPeloBackend() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        String operacaoId = "chave-forjada-" + System.nanoTime();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", operacaoId);
        payload.put("userId", f.executor().getId());
        payload.put("alteracoes", Map.of("chaves", List.of(payloadDaChave(chaveRetirada(f)))));
        payload.put("criados", Map.of("notificacoes", List.of(Map.of(
                "id", -991,
                "tipo", "chave",
                "titulo", "Forjada",
                "msg", "O cliente tentou escolher o destinatario.",
                "paraPerfil", "recepcao",
                "paraId", f.executor().getId(),
                "unidadeId", f.chave().getUnidadeId(),
                "lida", false))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isForbidden());

        Chave atual = chaves.findById(f.chave().getId()).orElseThrow();
        assertThat(atual.getStatus()).isEqualTo(StatusChave.DISPONIVEL);
        assertThat(atual.getInstrutorId()).isNull();
        assertThat(atual.getPegaEm()).isNull();
        assertThat(notificacoes.findAll()).filteredOn(n -> f.responsavel().getId().equals(n.getParaId()))
                .isEmpty();
        assertThat(notificacoes.findAll()).filteredOn(n -> "Forjada".equals(n.getTitulo()))
                .isEmpty();
        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    @Test
    void falhaPosteriorNoLoteFazRollbackDaChaveENotificacao() throws Exception {
        Fixture f = fixture();
        autenticar(f.executor());
        Map<String, Object> invalida = payloadDaChave(chaveRetirada(f));
        invalida.put("codigo", "");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "chave-rollback-" + System.nanoTime());
        payload.put("userId", f.executor().getId());
        payload.put("alteracoes", Map.of("chaves", List.of(invalida)));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(payload)))
                .andExpect(status().isBadRequest());

        assertThat(chaves.findById(f.chave().getId()))
                .hasValueSatisfying(c -> assertThat(c.getStatus()).isEqualTo(StatusChave.DISPONIVEL));
        assertThat(notificacoesPorDestinatario(f)).isEmpty();
    }

    private Chave copia(Chave origem) {
        Chave c = new Chave();
        c.setId(origem.getId());
        c.setCodigo(origem.getCodigo());
        c.setSalaId(origem.getSalaId());
        c.setAndar(origem.getAndar());
        c.setStatus(origem.getStatus());
        c.setInstrutorId(origem.getInstrutorId());
        c.setPegaEm(origem.getPegaEm());
        c.setUnidadeId(origem.getUnidadeId());
        return c;
    }

    private Chave fNow(Chave chave) {
        return chave;
    }

    private Chave chaveRetirada(Fixture f) {
        Chave c = copia(f.chave());
        c.setStatus(StatusChave.RETIRADA);
        c.setInstrutorId(f.responsavel().getId());
        c.setPegaEm(PEGADA_EM);
        return c;
    }

    private Chave chaveDisponivel(Fixture f) {
        Chave c = copia(f.chave());
        c.setStatus(StatusChave.DISPONIVEL);
        c.setInstrutorId(null);
        c.setPegaEm(null);
        return c;
    }

    private String payloadAlteracao(Fixture f, Chave chave) throws Exception {
        return payloadComAlteracao(f.executor().getId(), payloadDaChave(chave));
    }

    private String payloadComAlteracao(Long userId, Map<String, Object> item) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "chave-" + System.nanoTime());
        payload.put("userId", userId);
        payload.put("alteracoes", Map.of("chaves", List.of(item)));
        return mapper.writeValueAsString(payload);
    }

    private Map<String, Object> payloadDaChave(Chave c) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", c.getId());
        item.put("codigo", c.getCodigo());
        item.put("salaId", c.getSalaId());
        item.put("andar", c.getAndar());
        item.put("status", c.getStatus().json());
        item.put("instrutorId", c.getInstrutorId());
        item.put("pegaEm", c.getPegaEm() == null ? null : c.getPegaEm().toString());
        item.put("unidadeId", c.getUnidadeId());
        return item;
    }

    private Notificacao unicaNotificacao(Fixture f) {
        List<Notificacao> resultado = notificacoesPorDestinatario(f);
        assertThat(resultado).hasSize(1);
        return resultado.get(0);
    }

    private List<Notificacao> notificacoesPorDestinatario(Fixture f) {
        return notificacoes.findAll().stream()
                .filter(n -> f.responsavel().getId().equals(n.getParaId()))
                .toList();
    }

    private void autenticar(Usuario usuario) {
        var autenticacao = new TestingAuthenticationToken(
                usuario.getEmail(), "n/a", "ROLE_" + usuario.getPerfil().name());
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Fixture fixture() {
        return criarFixture(false);
    }

    private Fixture fixtureRetirada() {
        return criarFixture(true);
    }

    private Fixture criarFixture(boolean retirada) {
        long base = Math.abs(System.nanoTime() % 1_000_000);
        Unidade unidade = unidade(980_000L + base, "Unidade chave notificacao " + base);
        Sala sala = sala(981_000L + base, unidade.getId());
        Usuario executor = usuario(982_000L + base, Perfil.RECEPCAO, unidade.getId());
        Usuario responsavel = usuario(982_100L + base, Perfil.INSTRUTOR, unidade.getId());
        Usuario novoResponsavel = usuario(982_200L + base, Perfil.INSTRUTOR, unidade.getId());
        usuarios.saveAllAndFlush(List.of(executor, responsavel, novoResponsavel));

        Chave chave = new Chave();
        chave.setId(983_000L + base);
        chave.setCodigo("CH-SYNC-" + base);
        chave.setSalaId(sala.getId());
        chave.setAndar("Terreo");
        chave.setUnidadeId(unidade.getId());
        chave.setStatus(retirada ? StatusChave.RETIRADA : StatusChave.DISPONIVEL);
        if (retirada) {
            chave.setInstrutorId(responsavel.getId());
            chave.setPegaEm(PEGADA_EM);
        }
        chaves.saveAndFlush(chave);

        return new Fixture(unidade, sala, executor, responsavel, novoResponsavel, chave);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("chavenotif." + id + "@senac.test");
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
        sala.setNome("Sala chave " + id);
        sala.setTipo("Sala");
        sala.setCapacidade(20);
        sala.setUnidadeId(unidadeId);
        sala.setTurnosDisponiveis(List.of("Matutino"));
        sala.setAtiva(true);
        return salas.saveAndFlush(sala);
    }

    private record Fixture(
            Unidade unidade,
            Sala sala,
            Usuario executor,
            Usuario responsavel,
            Usuario novoResponsavel,
            Chave chave) {
    }
}
