package conecta.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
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
class SincNotificacaoAtualizacaoTest {
    private static final Instant CRIADA_EM = Instant.parse("2026-01-01T12:00:00Z");

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private UnidadeRepository unidades;
    @Autowired private NotificacaoRepository notificacoes;
    @Autowired private SincOperacaoRepository operacoes;
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void destinatarioMarcaUnicaAlteracaoDeLeituraComoLida() throws Exception {
        Fixture f = fixture();
        autenticar(f.destinatario());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), true)))
                .andExpect(status().isOk());

        assertThat(notificacoes.findById(f.protonotificacao().getId()))
                .hasValueSatisfying(n -> assertThat(n.isLida()).isTrue());
    }

    @Test
    void payloadIdenticoEhAceitoSemEscrita() throws Exception {
        Fixture f = fixture();
        autenticar(f.destinatario());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), f.protonotificacao().isLida())))
                .andExpect(status().isOk());

        assertThat(notificacoes.findById(f.protonotificacao().getId()))
                .hasValueSatisfying(n -> assertThat(n.isLida()).isFalse());
    }

    @Test
    void terceiroMesmaUnidadeNaoAlteraPessoalAlheia() throws Exception {
        Fixture f = fixture();
        autenticar(f.coordenadorMesmaUnidade());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), true)))
                .andExpect(status().isForbidden());

        assertPersistidaIgual(f.protonotificacao());
    }

    @Test
    void terceiroOutraUnidadeNaoAlteraPessoalAlheia() throws Exception {
        Fixture f = fixture();
        autenticar(f.coordenadorOutraUnidade());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), true)))
                .andExpect(status().isForbidden());

        assertPersistidaIgual(f.protonotificacao());
    }

    @Test
    void adminNaoAlteraPessoalDeTerceiro() throws Exception {
        Fixture f = fixture();
        autenticar(f.admin());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), true)))
                .andExpect(status().isForbidden());

        assertPersistidaIgual(f.protonotificacao());
    }

    @Test
    void destinatarioSemUnidadeMarcaPessoalComUnidadeNula() throws Exception {
        Fixture f = fixture();
        f.protonotificacao().setUnidadeId(null);
        notificacoes.saveAndFlush(f.protonotificacao());
        autenticar(f.destinatario());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), true)))
                .andExpect(status().isOk());

        assertThat(notificacoes.findById(f.protonotificacao().getId()))
                .hasValueSatisfying(n -> assertThat(n.isLida()).isTrue());
    }

    @Test
    void camposImutaveisNaoPodemSerAlteradosPeloPayload() throws Exception {
        Fixture f = fixture();
        autenticar(f.destinatario());

        assertAlteraCampoNegado(f, "titulo", "Titulo adulterado");
        assertAlteraCampoNegado(f, "msg", "Mensagem adulterada");
        assertAlteraCampoNegado(f, "tipo", "aviso");
        assertAlteraCampoNegado(f, "paraId", f.outroUsuario().getId());
        assertAlteraCampoNegado(f, "paraPerfil", "coordenador");
        assertAlteraCampoNegado(f, "unidadeId", f.outraUnidade().getId());
        assertAlteraCampoNegado(f, "criadaEm", "2026-01-02T12:00:00Z");

        assertPersistidaIgual(f.protonotificacao());
    }

    @Test
    void payloadNaoPodeReverterLidaNemTransformarPessoalEmColetiva() throws Exception {
        Fixture f = fixture();
        f.protonotificacao().setLida(true);
        notificacoes.saveAndFlush(f.protonotificacao());
        autenticar(f.destinatario());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.protonotificacao(), false)))
                .andExpect(status().isForbidden());

        Map<String, Object> coletiva = payloadDaNotificacao(f.protonotificacao());
        coletiva.put("paraId", null);
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadComAlteracao(coletiva)))
                .andExpect(status().isForbidden());

        assertThat(notificacoes.findById(f.protonotificacao().getId()))
                .hasValueSatisfying(n -> {
                    assertThat(n.isLida()).isTrue();
                    assertThat(n.getParaId()).isEqualTo(f.destinatario().getId());
                });
    }

    @Test
    void coletivaNaoPodeSerAlteradaNemMarcadaComoLida() throws Exception {
        Fixture f = fixture();
        autenticar(f.coordenadorMesmaUnidade());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.coletiva(), true)))
                .andExpect(status().isForbidden());

        assertPersistidaIgual(f.coletiva());
    }

    @Test
    void semAudienciaNaoPodeSerAtualizada() throws Exception {
        Fixture f = fixture();
        autenticar(f.coordenadorMesmaUnidade());

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadAlteracao(f.semAudiencia(), true)))
                .andExpect(status().isForbidden());

        assertPersistidaIgual(f.semAudiencia());
    }

    @Test
    void remocaoDeNotificacaoEhNegadaParaTodosOsPerfis() throws Exception {
        Fixture f = fixture();

        for (Usuario executor : List.of(
                f.admin(), f.coordenadorMesmaUnidade(), f.destinatario(), f.recepcao())) {
            autenticar(executor);
            mockMvc.perform(post("/api/sinc")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payloadRemocao(f.protonotificacao().getId())))
                    .andExpect(status().isForbidden());
        }

        assertThat(notificacoes.findById(f.protonotificacao().getId())).isPresent();
    }

    @Test
    void loteInvalidoNaoPersisteAlteracoesAnterioresDoMesmoLote() throws Exception {
        Fixture f = fixture();
        autenticar(f.destinatario());
        Map<String, Object> alteracaoValida = payloadDaNotificacao(f.protonotificacao());
        alteracaoValida.put("lida", true);
        Map<String, Object> alteracaoInvalida = payloadDaNotificacao(f.coletiva());
        alteracaoInvalida.put("lida", true);
        String payload = mapper.writeValueAsString(Map.of(
                "operacaoId", "lote-notificacao-invalido-" + f.sufixo(),
                "userId", f.destinatario().getId(),
                "alteracoes", Map.of("notificacoes", List.of(alteracaoValida, alteracaoInvalida))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());

        assertThat(notificacoes.findById(f.protonotificacao().getId()))
                .hasValueSatisfying(n -> assertThat(n.isLida()).isFalse());
        assertThat(notificacoes.findById(f.coletiva().getId()))
                .hasValueSatisfying(n -> assertThat(n.isLida()).isFalse());
    }

    @Test
    void loteRejeitadoNaoEhRegistradoParaIdempotencia() throws Exception {
        Fixture f = fixture();
        autenticar(f.coordenadorMesmaUnidade());
        String operacaoId = "lote-rejeitado-" + f.sufixo();
        String payload = mapper.writeValueAsString(Map.of(
                "operacaoId", operacaoId,
                "userId", f.coordenadorMesmaUnidade().getId(),
                "alteracoes", Map.of("notificacoes", List.of(payloadDaNotificacao(f.protonotificacao())))));

        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());

        assertThat(operacoes.findById(operacaoId)).isEmpty();
    }

    private void assertAlteraCampoNegado(Fixture f, String campo, Object valor) throws Exception {
        Map<String, Object> item = payloadDaNotificacao(f.protonotificacao());
        item.put(campo, valor);
        item.put("lida", true);
        mockMvc.perform(post("/api/sinc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadComOperacao(f.destinatario().getId(), item)))
                .andExpect(status().isForbidden());
        assertPersistidaIgual(f.protonotificacao());
    }

    private void assertPersistidaIgual(Notificacao esperada) {
        Notificacao atual = notificacoes.findById(esperada.getId()).orElseThrow();
        assertThat(atual.getTipo()).isEqualTo(esperada.getTipo());
        assertThat(atual.getTitulo()).isEqualTo(esperada.getTitulo());
        assertThat(atual.getMsg()).isEqualTo(esperada.getMsg());
        assertThat(atual.getParaId()).isEqualTo(esperada.getParaId());
        assertThat(atual.getParaPerfil()).isEqualTo(esperada.getParaPerfil());
        assertThat(atual.getUnidadeId()).isEqualTo(esperada.getUnidadeId());
        assertThat(atual.isLida()).isEqualTo(esperada.isLida());
        assertThat(atual.getCriadaEm()).isEqualTo(esperada.getCriadaEm());
    }

    private String payloadAlteracao(Notificacao notificacao, boolean lida) throws Exception {
        Map<String, Object> item = payloadDaNotificacao(notificacao);
        item.put("lida", lida);
        return payloadComOperacao(notificacao.getParaId(), item);
    }

    private String payloadComAlteracao(Map<String, Object> item) throws Exception {
        Object paraId = item.get("paraId");
        return payloadComOperacao(paraId instanceof Number n ? n.longValue() : null, item);
    }

    private String payloadComOperacao(Long userId, Map<String, Object> item) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "notificacao-" + System.nanoTime());
        if (userId != null) payload.put("userId", userId);
        payload.put("alteracoes", Map.of("notificacoes", List.of(item)));
        return mapper.writeValueAsString(payload);
    }

    private String payloadRemocao(Long id) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("operacaoId", "remocao-notificacao-" + System.nanoTime());
        payload.put("remocoes", Map.of("notificacoes", List.of(id)));
        return mapper.writeValueAsString(payload);
    }

    private Map<String, Object> payloadDaNotificacao(Notificacao n) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", n.getId());
        item.put("tipo", n.getTipo());
        item.put("titulo", n.getTitulo());
        item.put("msg", n.getMsg());
        item.put("paraPerfil", n.getParaPerfil());
        item.put("paraId", n.getParaId());
        item.put("unidadeId", n.getUnidadeId());
        item.put("lida", n.isLida());
        item.put("criadaEm", n.getCriadaEm().toString());
        return item;
    }

    private void autenticar(Usuario usuario) {
        var autenticacao = new TestingAuthenticationToken(
                usuario.getEmail(), "n/a", "ROLE_" + usuario.getPerfil().name());
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Fixture fixture() {
        String sufixo = String.valueOf(System.nanoTime());
        Unidade unidade = unidade(991_000L + Math.abs(sufixo.hashCode() % 10000), "Unidade sinc notificacao " + sufixo);
        Unidade outraUnidade = unidade(992_000L + Math.abs(sufixo.hashCode() % 10000), "Outra unidade sinc " + sufixo);

        Usuario admin = usuario(993001L, Perfil.ADMIN, unidade.getId());
        Usuario destinatario = usuario(993002L, Perfil.INSTRUTOR, unidade.getId());
        Usuario outro = usuario(993003L, Perfil.INSTRUTOR, unidade.getId());
        Usuario coordenador = usuario(993004L, Perfil.COORDENADOR, unidade.getId());
        Usuario coordenadorOutra = usuario(993005L, Perfil.COORDENADOR, outraUnidade.getId());
        Usuario recepcao = usuario(993006L, Perfil.RECEPCAO, unidade.getId());
        usuarios.saveAllAndFlush(List.of(admin, destinatario, outro, coordenador, coordenadorOutra, recepcao));

        Notificacao pessoal = notificacao(994001L, "instrutor", destinatario.getId(), unidade.getId(), false);
        Notificacao coletiva = notificacao(994002L, "coordenador", null, unidade.getId(), false);
        Notificacao semAudiencia = notificacao(994003L, null, null, unidade.getId(), false);
        notificacoes.saveAllAndFlush(List.of(pessoal, coletiva, semAudiencia));

        return new Fixture(sufixo, unidade, outraUnidade, admin, destinatario, outro,
                coordenador, coordenadorOutra, recepcao, pessoal, coletiva, semAudiencia);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("syncnotif." + id + "@senac.test");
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

    private Notificacao notificacao(Long id, String paraPerfil, Long paraId, Long unidadeId, boolean lida) {
        Notificacao n = new Notificacao();
        n.setId(id);
        n.setTipo("info");
        n.setTitulo("Titulo original " + id);
        n.setMsg("Mensagem original " + id);
        n.setParaPerfil(paraPerfil);
        n.setParaId(paraId);
        n.setUnidadeId(unidadeId);
        n.setLida(lida);
        n.setCriadaEm(CRIADA_EM.plusSeconds(id));
        return n;
    }

    private record Fixture(
            String sufixo,
            Unidade unidade,
            Unidade outraUnidade,
            Usuario admin,
            Usuario destinatario,
            Usuario outroUsuario,
            Usuario coordenadorMesmaUnidade,
            Usuario coordenadorOutraUnidade,
            Usuario recepcao,
            Notificacao protonotificacao,
            Notificacao coletiva,
            Notificacao semAudiencia) {
    }
}
