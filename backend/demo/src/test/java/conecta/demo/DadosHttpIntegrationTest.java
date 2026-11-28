package conecta.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.SolicitacaoDataExpirada;
import conecta.demo.model.Notificacao;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.security.JwtService;
import conecta.demo.service.SeedService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-123456",
        "spring.datasource.url=jdbc:h2:mem:dados-http;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class DadosHttpIntegrationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> CHAVES = Set.of(
            "usuarios", "unidades", "salas", "turmas",
            "reservas", "chaves", "notificacoes", "solicitacoes");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwt;

    @Autowired
    private SeedService seed;

    @Autowired
    private SolicitacaoRepository solicitacoes;

    @Autowired
    private NotificacaoRepository notificacoes;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @BeforeEach
    void prepararFixture() {
        seed.semear();
        salvarSolicitacoesComDatasExpiradas();
        salvarNotificacoesDeEscopo();
    }

    @Test
    void adminRecebeJsonCompletoComConteudoEHistoricoDeExpiracao() throws Exception {
        JsonNode corpo = requisitarDados(admin());

        assertEquals(CHAVES, nomesDasChaves(corpo));
        assertTrue(contemId(corpo.get("salas"), 5001L));
        assertTrue(contemId(corpo.get("salas"), 5006L));
        assertTrue(contemId(corpo.get("solicitacoes"), 21001L));
        assertTrue(contemId(corpo.get("solicitacoes"), 21002L));
        assertTrue(contemId(corpo.get("notificacoes"), 22001L));
        assertTrue(contemId(corpo.get("notificacoes"), 22002L));
        assertTrue(contemId(corpo.get("notificacoes"), 22003L));

        JsonNode solicitacao = porId(corpo.get("solicitacoes"), 21001L);
        JsonNode expirada = solicitacao.get("datasExpiradas").get(0);
        assertEquals("2026-02-10", expirada.get("data").asText());
        assertEquals("auditoria-http", expirada.get("origem").asText());
        assertEquals("data vencida da unidade local", expirada.get("motivo").asText());
    }

    @Test
    void coordenadorRecebeSomenteRegistrosDaPropriaUnidade() throws Exception {
        JsonNode corpo = requisitarDados(coordenadorNorte());

        assertEquals(CHAVES, nomesDasChaves(corpo));
        assertTrue(contemId(corpo.get("salas"), 5001L));
        assertFalse(contemId(corpo.get("salas"), 5006L));
        assertTrue(contemId(corpo.get("usuarios"), 2L));
        assertFalse(contemId(corpo.get("usuarios"), 4L));
        assertTrue(contemId(corpo.get("turmas"), 6001L));
        assertFalse(contemId(corpo.get("turmas"), 6005L));
        assertTrue(contemId(corpo.get("reservas"), 7001L));
        assertFalse(contemId(corpo.get("reservas"), 7004L));
        assertTrue(contemId(corpo.get("chaves"), 8001L));
        assertFalse(contemId(corpo.get("chaves"), 8003L));
        assertTrue(contemId(corpo.get("unidades"), 1001L));
        assertTrue(contemId(corpo.get("unidades"), 1002L));
        assertTrue(contemId(corpo.get("solicitacoes"), 21001L));
        assertFalse(contemId(corpo.get("solicitacoes"), 21002L));
        assertTrue(contemId(corpo.get("notificacoes"), 22001L));
        assertTrue(contemId(corpo.get("notificacoes"), 22002L));
        assertFalse(contemId(corpo.get("notificacoes"), 22003L));
        assertEquals("auditoria-http",
                porId(corpo.get("solicitacoes"), 21001L)
                        .get("datasExpiradas").get(0).get("origem").asText());
    }

    @Test
    void coordenadorNaoCarregaEntidadesDeOutrasUnidades() throws Exception {
        var statistics = entityManager.getEntityManagerFactory()
                .unwrap(org.hibernate.SessionFactory.class)
                .getStatistics();

        statistics.clear();
        requisitarDados(admin());
        long entidadesAdmin = statistics.getEntityLoadCount();

        statistics.clear();
        requisitarDados(coordenadorNorte());
        long entidadesCoordenador = statistics.getEntityLoadCount();
        System.out.println("ENTITY_LOAD_COUNT_ADMIN=" + entidadesAdmin);
        System.out.println("ENTITY_LOAD_COUNT_COORDENADOR=" + entidadesCoordenador);

        assertTrue(entidadesCoordenador < entidadesAdmin,
                () -> "coordenador carregou " + entidadesCoordenador
                        + " entidades contra " + entidadesAdmin + " do ADMIN");
    }

    private JsonNode requisitarDados(String token) throws Exception {
        MvcResult resultado = mockMvc.perform(get("/api/dados")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return MAPPER.readTree(resultado.getResponse().getContentAsString());
    }

    private Set<String> nomesDasChaves(JsonNode corpo) {
        var nomes = new java.util.HashSet<String>();
        corpo.fieldNames().forEachRemaining(nomes::add);
        return nomes;
    }

    private boolean contemId(JsonNode colecao, long id) {
        for (JsonNode item : colecao) {
            if (item.path("id").asLong() == id) {
                return true;
            }
        }
        return false;
    }

    private JsonNode porId(JsonNode colecao, long id) {
        for (JsonNode item : colecao) {
            if (item.path("id").asLong() == id) {
                return item;
            }
        }
        throw new AssertionError("registro " + id + " não encontrado");
    }

    private void salvarSolicitacoesComDatasExpiradas() {
        solicitacoes.saveAll(List.of(
                solicitacao(21001L, 5001L, 13L, 1001L,
                        "data vencida da unidade local"),
                solicitacao(21002L, 5006L, 15L, 1002L,
                        "data vencida de outra unidade")));
        solicitacoes.flush();
    }

    private void salvarNotificacoesDeEscopo() {
        notificacoes.saveAll(List.of(
                notificacao(22001L, 1001L, null, "aviso local"),
                notificacao(22002L, 1002L, 2L, "aviso direto ao coordenador"),
                notificacao(22003L, 1002L, 3L, "aviso de outro usuario")));
        notificacoes.flush();
    }

    private Notificacao notificacao(long id, long unidadeId, Long paraId, String titulo) {
        Notificacao notificacao = new Notificacao();
        notificacao.setId(id);
        notificacao.setTipo("info");
        notificacao.setTitulo(titulo);
        notificacao.setMsg("mensagem de teste");
        notificacao.setParaPerfil("coordenador");
        notificacao.setParaId(paraId);
        notificacao.setUnidadeId(unidadeId);
        notificacao.setCriadaEm(Instant.parse("2026-02-12T12:00:00Z"));
        return notificacao;
    }

    private Solicitacao solicitacao(long id, long salaId, long instrutorId,
            long unidadeId, String motivoExpiracao) {
        Solicitacao solicitacao = new Solicitacao();
        solicitacao.setId(id);
        solicitacao.setSalaId(salaId);
        solicitacao.setInstrutorId(instrutorId);
        solicitacao.setData(LocalDate.of(2026, 2, 10));
        solicitacao.setTurnos(Set.of("MATUTINO"));
        solicitacao.setDiasSemana(Set.of("SEGUNDA"));
        solicitacao.setDatasEspecificas(List.of("2026-02-10"));
        solicitacao.setDatasExpiradas(List.of(new SolicitacaoDataExpirada(
                LocalDate.of(2026, 2, 10),
                Instant.parse("2026-02-11T12:00:00Z"),
                "auditoria-http",
                motivoExpiracao)));
        solicitacao.setUnidadeId(unidadeId);
        return solicitacao;
    }

    private String admin() {
        return jwt.gerar(1L, "Senac_GDF@Hotmail.com", "ADMIN");
    }

    private String coordenadorNorte() {
        return jwt.gerar(2L, "coord.asanorte@senacdf.com", "COORDENADOR");
    }
}
