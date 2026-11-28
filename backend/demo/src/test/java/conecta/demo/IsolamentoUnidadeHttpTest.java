package conecta.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import conecta.demo.security.JwtService;
import conecta.demo.service.SeedService;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Isolamento por unidade nas leituras do backend (Etapa 2).
 *
 * <p>O backend e a autoridade da unidade: quem nao e ADMIN nao pode listar,
 * ler por id nem gravar registros de outra unidade — inclusive quando omite
 * {@code unidadeId} (que passa a significar a propria unidade) ou fornece o
 * {@code unidadeId} de outra unidade (403). ADMIN mantem acesso global, a
 * sincronizacao continua funcional e os dados proprios continuam acessiveis.
 *
 * <p>Cada cenario valida os dados efetivamente devolvidos na resposta HTTP
 * (ids presentes/ausentes), nao apenas o status.
 *
 * <p>Espelha a montagem de {@link SecurityIdentityHttpTest}: JWT real, filtros
 * ativos e seed conhecido (unidades 1001-1010; uid1 ADMIN/1001, uid2
 * COORDENADOR/1001, uid4 COORDENADOR/1002, uid13 INSTRUTOR/1001, uid33
 * RECEPCAO/1001; salas 5001-5005 em 1001 e 5006-5010 em 1002; turmas
 * 6001-6004 em 1001 e 6005-6008 em 1002; reservas 7001-7003 em 1001,
 * 7031 (CANCELADA) em 1001 e 7004-7006 em 1002; chaves 8001-8002 em 1001 e
 * 8003-8004 em 1002; notificacoes 9001/9002 em 1001, 9003 em 1004 e 9004 em
 * 1005; solicitacoes 10001 em 1003, 10002 em 1004, 10003 em 1010 e 10004 em
 * 1009).
 */
@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-123456",
        "spring.datasource.url=jdbc:h2:mem:unidade-isolamento;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class IsolamentoUnidadeHttpTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private SeedService seed;

    @BeforeEach
    void semear() {
        seed.semear();
    }

    // ------------------------------------------------------------------
    // 1) ADMIN mantem acesso global
    // ------------------------------------------------------------------
    @Test
    void adminAcessaTodasAsUnidadesSemParametro() throws Exception {
        Set<Long> salas = ids(get("/api/salas"), admin());
        assertEquals(50, salas.size(), "ADMIN sem unidadeId deve ver todas as 50 salas");
        assertTrue(salas.contains(5001L), "ADMIN deve ver sala da unidade 1001");
        assertTrue(salas.contains(5006L), "ADMIN deve ver sala da unidade 1002");
        assertTrue(salas.contains(5050L), "ADMIN deve ver sala da unidade 1010");

        // ADMIN tambem pode pedir explicitamente a unidade de outro usuario.
        assertEquals(Set.of(6005L, 6006L, 6007L, 6008L),
                ids(get("/api/turmas").param("unidadeId", "1002"), admin()));
    }

    // ------------------------------------------------------------------
    // 2) COORDENADOR nao enxerga outra unidade
    // ------------------------------------------------------------------
    @Test
    void coordenadorDaUnidade1001NaoEnxerga1002() throws Exception {
        Set<Long> salas = ids(get("/api/salas"), coordNorte());
        assertEquals(Set.of(5001L, 5002L, 5003L, 5004L, 5005L), salas,
                "COORD de 1001 sem unidadeId deve ver apenas as salas de 1001");
        assertFalse(salas.contains(5006L), "COORD de 1001 nao pode ver sala de 1002");

        Set<Long> reservas = ids(get("/api/reservas"), coordNorte());
        assertEquals(Set.of(7001L, 7002L, 7003L, 7031L), reservas,
                "COORD de 1001 sem unidadeId deve ver apenas reservas de 1001");
        assertFalse(reservas.contains(7004L), "COORD de 1001 nao pode ver reserva de 1002");
    }

    // ------------------------------------------------------------------
    // 3) INSTRUTOR nao enxerga outra unidade
    // ------------------------------------------------------------------
    @Test
    void instrutorNaoEnxergaOutraUnidade() throws Exception {
        Set<Long> turmas = ids(get("/api/turmas"), instrutorNorte());
        assertEquals(Set.of(6001L, 6002L, 6003L, 6004L), turmas,
                "INSTRUTOR de 1001 sem unidadeId deve ver apenas turmas de 1001");
        assertFalse(turmas.contains(6005L), "INSTRUTOR de 1001 nao pode ver turma de 1002");
    }

    // ------------------------------------------------------------------
    // 4) RECEPCAO nao enxerga outra unidade
    // ------------------------------------------------------------------
    @Test
    void recepcaoNaoEnxergaOutraUnidade() throws Exception {
        Set<Long> chaves = ids(get("/api/chaves"), recepcaoNorte());
        assertEquals(Set.of(8001L, 8002L), chaves,
                "RECEPCAO de 1001 sem unidadeId deve ver apenas chaves de 1001");
        assertFalse(chaves.contains(8003L), "RECEPCAO de 1001 nao pode ver chave de 1002");
    }

    // ------------------------------------------------------------------
    // 5) Omitir unidadeId nao vaza dados de outra unidade
    // ------------------------------------------------------------------
    @Test
    void omitirUnidadeIdNaoVazaDadosDeOutraUnidade() throws Exception {
        // COORD de 1002: sem parametro, o escopo vira a propria unidade.
        Set<Long> salas = ids(get("/api/salas"), coordSul());
        assertEquals(Set.of(5006L, 5007L, 5008L, 5009L, 5010L), salas,
                "COORD de 1002 sem unidadeId deve ver apenas salas de 1002");
        assertFalse(salas.contains(5001L), "vazamento: sala de 1001 apareceu para 1002");

        Set<Long> reservas = ids(get("/api/reservas"), coordSul());
        assertEquals(Set.of(7004L, 7005L, 7006L), reservas,
                "COORD de 1002 sem unidadeId deve ver apenas reservas de 1002");
        assertFalse(reservas.contains(7001L), "vazamento: reserva de 1001 apareceu para 1002");
        assertFalse(reservas.contains(7031L), "vazamento: reserva cancelada de 1001 apareceu para 1002");

        // Notificacoes e solicitacoes seguem a mesma regra de escopo.
        assertTrue(ids(get("/api/notificacoes"), coordSul()).isEmpty(),
                "1002 nao possui notificacoes no seed; a resposta deve ser vazia");
        assertTrue(ids(get("/api/solicitacoes"), coordSul()).isEmpty(),
                "1001/1002 nao possuem solicitacoes no seed; a resposta deve ser vazia");

        // Contra-prova: ADMIN sem parametro continua vendo tudo (inclui 1001).
        Set<Long> reservasAdmin = ids(get("/api/reservas"), admin());
        assertEquals(31, reservasAdmin.size(), "ADMIN sem unidadeId deve ver as 31 reservas");
        assertTrue(reservasAdmin.contains(7001L) && reservasAdmin.contains(7031L));
    }

    // ------------------------------------------------------------------
    // 6) Unidade estrangeira explicita e negada (403)
    // ------------------------------------------------------------------
    @Test
    void unidadeEstrangeiraExplicitaEhNegada() throws Exception {
        // COORD de 1001 pedindo 1002 em todos os recursos de listagem.
        for (String recurso : new String[]{"salas", "turmas", "reservas", "chaves", "solicitacoes"}) {
            espera(get("/api/" + recurso).param("unidadeId", "1002"), coordNorte(), status().isForbidden());
        }
        // INSTRUTOR e RECEPCAO de 1001 pedindo 1002.
        espera(get("/api/turmas").param("unidadeId", "1002"), instrutorNorte(), status().isForbidden());
        espera(get("/api/salas").param("unidadeId", "1002"), recepcaoNorte(), status().isForbidden());
        // COORD de 1002 pedindo 1001.
        espera(get("/api/salas").param("unidadeId", "1001"), coordSul(), status().isForbidden());
    }

    // ------------------------------------------------------------------
    // 7) Registro por id de outra unidade e negado (403)
    // ------------------------------------------------------------------
    @Test
    void registroPorIdDeOutraUnidadeEhNegado() throws Exception {
        espera(get("/api/salas/5006"), coordNorte(), status().isForbidden());
        espera(get("/api/turmas/6005"), instrutorNorte(), status().isForbidden());
        espera(get("/api/chaves/8003"), recepcaoNorte(), status().isForbidden());
        espera(get("/api/reservas/7004"), coordNorte(), status().isForbidden());
        // Solicitacao da unidade 1003 tambem e estranha para 1001.
        espera(get("/api/solicitacoes/10001"), coordNorte(), status().isForbidden());
        espera(get("/api/solicitacoes/10003"), instrutorNorte(), status().isForbidden());

        // Payload de criacao com unidade de outro usuario tambem e negado.
        mockMvc.perform(post("/api/salas")
                        .header("Authorization", "Bearer " + coordNorte())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Tentativa indevida\",\"tipo\":\"Sala Comum\","
                                + "\"capacidade\":30,\"andar\":\"Terreo\",\"bloco\":\"A\","
                                + "\"unidadeId\":1002}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // 8) Sincronizacao continua funcional
    // ------------------------------------------------------------------
    @Test
    void sincronizacaoContinuaFuncional() throws Exception {
        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"iso-sync-admin\",\"userId\":1}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + coordNorte())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"iso-sync-coord\",\"userId\":2}"))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------
    // 9) Dados proprios continuam acessiveis
    // ------------------------------------------------------------------
    @Test
    void dadosPropriosAcessiveis() throws Exception {
        // Proprios por listagem.
        assertEquals(Set.of(5001L, 5002L, 5003L, 5004L, 5005L),
                ids(get("/api/salas"), coordNorte()));
        assertEquals(Set.of(8001L, 8002L), ids(get("/api/chaves"), recepcaoNorte()));

        // Proprios por id.
        espera(get("/api/salas/5001"), coordNorte(), status().isOk());
        espera(get("/api/turmas/6001"), instrutorNorte(), status().isOk());
        espera(get("/api/turmas/6005"), coordSul(), status().isOk());
        espera(get("/api/chaves/8001"), recepcaoNorte(), status().isOk());

        // Notificacoes por perfil: apenas perfis compativeis veem as proprias.
        Set<Long> notifsCoord = ids(get("/api/notificacoes"), coordNorte());
        assertTrue(notifsCoord.contains(9001L),
                "notificacao para 'coordenador' deve ser acessivel a COORD de 1001");
        assertFalse(notifsCoord.contains(9002L),
                "notificacao para 'recepcao' nao deve vazar para COORD de 1001");
        assertFalse(notifsCoord.contains(9003L), "notificacao de 1004 nao pode vazar para 1001");
        assertFalse(notifsCoord.contains(9004L), "notificacao de 1005 nao pode vazar para 1001");

        // RECEPCAO da mesma unidade ve a notificacao dirigida ao seu perfil.
        Set<Long> notifsRecepcao = ids(get("/api/notificacoes"), recepcaoNorte());
        assertTrue(notifsRecepcao.contains(9002L),
                "notificacao para 'recepcao' deve ser acessivel a RECEPCAO de 1001");
    }

    // ------------------------------------------------------------------
    // Branch de listagem por instrutorId tambem respeita o escopo
    // ------------------------------------------------------------------
    @Test
    void listagemPorInstrutorIdRespeitaEscopo() throws Exception {
        // Instrutor 17 pertence a 1003: resultado vazio para INSTRUTOR de 1001...
        assertTrue(ids(get("/api/solicitacoes").param("instrutorId", "17"), instrutorNorte()).isEmpty(),
                "solicitacoes de instrutor de outra unidade nao devem aparecer");
        // ...e visivel para ADMIN.
        assertEquals(Set.of(10001L),
                ids(get("/api/solicitacoes").param("instrutorId", "17"), admin()));
    }

    // ------------------------------------------------------------------
    // Marcar notificacao como lida tambem respeita o escopo
    // ------------------------------------------------------------------
    @Test
    void marcarNotificacaoComoLidaRespeitaEscopo() throws Exception {
        // Notificacao da propria unidade (1001) -> permitido.
        espera(post("/api/notificacoes/9001/lida"), coordNorte(), status().isOk());
        // Notificacao de outra unidade (1004) -> negado.
        espera(post("/api/notificacoes/9003/lida"), coordNorte(), status().isForbidden());
        // Notificacao de 1001 negada para COORD de 1002.
        espera(post("/api/notificacoes/9001/lida"), coordSul(), status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Notificacoes no /api/dados tambem respeitam o perfil do destinatario
    // ------------------------------------------------------------------
    @Test
    void dadosNotificacoesNaoVazamEntrePerfis() throws Exception {
        JsonNode coord = requisitarDados(coordNorte());
        JsonNode recepcao = requisitarDados(recepcaoNorte());

        assertTrue(contemId(coord.get("notificacoes"), 9001L),
                "COORD deve receber a notificacao para 'coordenador'");
        assertFalse(contemId(coord.get("notificacoes"), 9002L),
                "COORD nao deve receber a notificacao para 'recepcao'");

        assertFalse(contemId(recepcao.get("notificacoes"), 9001L),
                "RECEPCAO nao deve receber a notificacao para 'coordenador'");
        assertTrue(contemId(recepcao.get("notificacoes"), 9002L),
                "RECEPCAO deve receber a notificacao para 'recepcao'");
    }
    // ------------------------------------------------------------------
    private String admin() {
        return jwt.gerar(1L, "Senac_GDF@Hotmail.com", "ADMIN");
    }

    private String coordNorte() {
        return jwt.gerar(2L, "coord.asanorte@senacdf.com", "COORDENADOR");
    }

    private String coordSul() {
        return jwt.gerar(4L, "coord.asasul@senacdf.com", "COORDENADOR");
    }

    private String instrutorNorte() {
        return jwt.gerar(13L, "katia.barros@senacdf.com", "INSTRUTOR");
    }

    private String recepcaoNorte() {
        return jwt.gerar(33L, "recep.asanorte@senacdf.com", "RECEPCAO");
    }

    private JsonNode requisitarDados(String token) throws Exception {
        MvcResult resultado = mockMvc.perform(get("/api/dados")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return MAPPER.readTree(resultado.getResponse().getContentAsString());
    }

    private boolean contemId(JsonNode colecao, long id) {
        for (JsonNode item : colecao) {
            if (item.path("id").asLong() == id) return true;
        }
        return false;
    }
    private void espera(MockHttpServletRequestBuilder requisicao, String token,
            org.springframework.test.web.servlet.ResultMatcher... esperado) throws Exception {
        mockMvc.perform(requisicao.header("Authorization", "Bearer " + token))
                .andExpectAll(esperado);
    }

    /** Executa a requisicao autenticada, espera 200 e extrai os ids do JSON. */
    private Set<Long> ids(MockHttpServletRequestBuilder requisicao, String token) throws Exception {
        MvcResult resultado = mockMvc.perform(requisicao.header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        String json = resultado.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Set<Long> ids = new HashSet<>();
        for (JsonNode item : MAPPER.readTree(json)) {
            ids.add(item.get("id").asLong());
        }
        return ids;
    }
}
