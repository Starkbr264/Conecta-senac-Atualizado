package conecta.demo;

import conecta.demo.config.TestSecurityConfig;
import conecta.demo.model.Chave;
import conecta.demo.model.HistoricoChave;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.HistoricoChaveRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=teste-historico-chaves-seguro-32-caracteres-12345"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestSecurityConfig.class)
class ChaveHistoricoTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HistoricoChaveRepository historicos;

    @Autowired
    private ChaveRepository chaves;

    @Autowired
    private SalaRepository salas;

    @Autowired
    private UnidadeRepository unidades;

    @Autowired
    private UsuarioRepository usuarios;

    private final ObjectMapper mapper = new ObjectMapper();

    private Unidade unidadeA;
    private Unidade unidadeB;
    private Sala salaA;
    private Sala salaB;
    private Usuario instrutorA;
    private Usuario instrutorB;
    private Chave chaveA;
    private Chave chaveB;

    @BeforeEach
    void setUp() {
        historicos.deleteAll();

        long baseId = 80000L;
        // Limpa apenas os registros de fixture deste teste caso existam de execucao anterior
        List.of(baseId + 1, baseId + 2).forEach(id -> {
            if (chaves.existsById(id)) chaves.deleteById(id);
            if (usuarios.existsById(id)) usuarios.deleteById(id);
            if (salas.existsById(id)) salas.deleteById(id);
            if (unidades.existsById(id)) unidades.deleteById(id);
        });

        unidadeA = criarUnidade(baseId + 1, "Unidade Historico A", "70010-001");
        unidadeB = criarUnidade(baseId + 2, "Unidade Historico B", "70010-002");

        salaA = criarSala(baseId + 1, "Lab Informatica 01", unidadeA.getId());
        salaB = criarSala(baseId + 2, "Auditorio Central", unidadeB.getId());

        instrutorA = criarInstrutor(baseId + 1, "Carlos Silva", "carlos.hist@senac.test", unidadeA.getId());
        instrutorB = criarInstrutor(baseId + 2, "Marina Souza", "marina.hist@senac.test", unidadeB.getId());

        chaveA = criarChave(baseId + 1, "CH-LAB-01", salaA.getId(), unidadeA.getId());
        chaveB = criarChave(baseId + 2, "CH-AUD-02", salaB.getId(), unidadeB.getId());
    }

    @Test
    @DisplayName("Retirada com operador/observacao e devolucao com body gravam historico completo na ordem DESC")
    void retiradaEDevolucaoComBodyGravamHistoricoCompleto() throws Exception {
        // 1) Retirada com operadorRecepcao e observacao
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/retirada")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + instrutorA.getId()
                                + ",\"operadorRecepcao\":\"  Ana Recepcao  \""
                                + ",\"observacao\":\"  Aula pratica de redes  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pega"))
                .andExpect(jsonPath("$.instrutorId").value(instrutorA.getId()));

        Thread.sleep(20);

        // 2) Devolucao com body — deve capturar instrutorA ANTES de limpar chave.instrutorId
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/devolucao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operadorRecepcao\":\"Bruno Portaria\","
                                + "\"observacao\":\"Chave devolvida intacta\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("disponivel"))
                .andExpect(jsonPath("$.instrutorId").isEmpty())
                .andExpect(jsonPath("$.pegaEm").isEmpty());

        // 3) Consulta via GET /api/chaves/{id}/historico — ordenado por dataHora DESC
        String json = mockMvc.perform(get("/api/chaves/" + chaveA.getId() + "/historico"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                // Primeiro item: DEVOLUCAO (mais recente)
                .andExpect(jsonPath("$[0].chaveId").value(chaveA.getId()))
                .andExpect(jsonPath("$[0].chaveCodigo").value("CH-LAB-01"))
                .andExpect(jsonPath("$[0].salaId").value(salaA.getId()))
                .andExpect(jsonPath("$[0].salaNome").value("Lab Informatica 01"))
                .andExpect(jsonPath("$[0].unidadeId").value(unidadeA.getId()))
                .andExpect(jsonPath("$[0].acao").value("DEVOLUCAO"))
                .andExpect(jsonPath("$[0].statusAnterior").value("RETIRADA"))
                .andExpect(jsonPath("$[0].statusNovo").value("DISPONIVEL"))
                .andExpect(jsonPath("$[0].instrutorId").value(instrutorA.getId()))
                .andExpect(jsonPath("$[0].instrutorNome").value("Carlos Silva"))
                .andExpect(jsonPath("$[0].operadorRecepcao").value("Bruno Portaria"))
                .andExpect(jsonPath("$[0].observacao").value("Chave devolvida intacta"))
                .andExpect(jsonPath("$[0].dataHora").isString())
                // Segundo item: RETIRADA (anterior)
                .andExpect(jsonPath("$[1].chaveId").value(chaveA.getId()))
                .andExpect(jsonPath("$[1].chaveCodigo").value("CH-LAB-01"))
                .andExpect(jsonPath("$[1].salaId").value(salaA.getId()))
                .andExpect(jsonPath("$[1].salaNome").value("Lab Informatica 01"))
                .andExpect(jsonPath("$[1].unidadeId").value(unidadeA.getId()))
                .andExpect(jsonPath("$[1].acao").value("RETIRADA"))
                .andExpect(jsonPath("$[1].statusAnterior").value("DISPONIVEL"))
                .andExpect(jsonPath("$[1].statusNovo").value("RETIRADA"))
                .andExpect(jsonPath("$[1].instrutorId").value(instrutorA.getId()))
                .andExpect(jsonPath("$[1].instrutorNome").value("Carlos Silva"))
                .andExpect(jsonPath("$[1].operadorRecepcao").value("Ana Recepcao"))
                .andExpect(jsonPath("$[1].observacao").value("Aula pratica de redes"))
                .andExpect(jsonPath("$[1].dataHora").isString())
                .andReturn().getResponse().getContentAsString();

        JsonNode array = mapper.readTree(json);
        Instant tDevolucao = Instant.parse(array.get(0).get("dataHora").asString());
        Instant tRetirada = Instant.parse(array.get(1).get("dataHora").asString());
        assertThat(tDevolucao).isAfter(tRetirada);
    }

    @Test
    @DisplayName("Retrocompatibilidade: retirada somente com instrutorId e devolucao sem body funcionam")
    void retrocompatibilidadeRetiradaLegadaEDevolucaoSemBody() throws Exception {
        // Retirada no formato antigo: apenas instrutorId
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/retirada")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + instrutorA.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pega"));

        Thread.sleep(20);

        // Devolucao sem body e sem Content-Type (formato antigo)
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/devolucao"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("disponivel"))
                .andExpect(jsonPath("$.instrutorId").isEmpty());

        mockMvc.perform(get("/api/chaves/" + chaveA.getId() + "/historico"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].acao").value("DEVOLUCAO"))
                .andExpect(jsonPath("$[0].statusAnterior").value("RETIRADA"))
                .andExpect(jsonPath("$[0].statusNovo").value("DISPONIVEL"))
                .andExpect(jsonPath("$[0].instrutorId").value(instrutorA.getId()))
                .andExpect(jsonPath("$[0].instrutorNome").value("Carlos Silva"))
                .andExpect(jsonPath("$[0].operadorRecepcao").isEmpty())
                .andExpect(jsonPath("$[0].observacao").isEmpty())
                .andExpect(jsonPath("$[1].acao").value("RETIRADA"))
                .andExpect(jsonPath("$[1].operadorRecepcao").isEmpty())
                .andExpect(jsonPath("$[1].observacao").isEmpty());
    }

    @Test
    @DisplayName("GET /api/chaves/historico suporta consulta geral, por unidadeId, por chaveId e combinado")
    void filtrosDeHistoricoEOrdenacaoCronologica() throws Exception {
        // Evento 1: chaveA na unidadeA
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/retirada")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + instrutorA.getId() + ",\"operadorRecepcao\":\"Op A\"}"))
                .andExpect(status().isOk());

        Thread.sleep(20);

        // Evento 2: chaveB na unidadeB
        mockMvc.perform(post("/api/chaves/" + chaveB.getId() + "/retirada")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instrutorId\":" + instrutorB.getId() + ",\"operadorRecepcao\":\"Op B\"}"))
                .andExpect(status().isOk());

        Thread.sleep(20);

        // Evento 3: devolucao chaveA na unidadeA
        mockMvc.perform(post("/api/chaves/" + chaveA.getId() + "/devolucao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operadorRecepcao\":\"   \",\"observacao\":\"\"}"))
                .andExpect(status().isOk());

        // Sem filtro: 3 registros em ordem DESC (Evento 3, Evento 2, Evento 1)
        String todosJson = mockMvc.perform(get("/api/chaves/historico"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].chaveCodigo").value("CH-LAB-01"))
                .andExpect(jsonPath("$[0].acao").value("DEVOLUCAO"))
                .andExpect(jsonPath("$[0].operadorRecepcao").isEmpty())
                .andExpect(jsonPath("$[0].observacao").isEmpty())
                .andExpect(jsonPath("$[1].chaveCodigo").value("CH-AUD-02"))
                .andExpect(jsonPath("$[1].salaNome").value("Auditorio Central"))
                .andExpect(jsonPath("$[1].instrutorNome").value("Marina Souza"))
                .andExpect(jsonPath("$[1].acao").value("RETIRADA"))
                .andExpect(jsonPath("$[2].chaveCodigo").value("CH-LAB-01"))
                .andExpect(jsonPath("$[2].acao").value("RETIRADA"))
                .andReturn().getResponse().getContentAsString();

        JsonNode todos = mapper.readTree(todosJson);
        // Confirma presenca exata dos 14 campos do Contrato Compartilhado
        JsonNode primeiro = todos.get(0);
        assertThat(primeiro.propertyNames()).containsExactlyInAnyOrder(
                "id", "chaveId", "chaveCodigo", "salaId", "salaNome", "unidadeId",
                "acao", "statusAnterior", "statusNovo", "instrutorId", "instrutorNome",
                "operadorRecepcao", "observacao", "dataHora"
        );

        // Filtro por unidadeId = unidadeB
        mockMvc.perform(get("/api/chaves/historico").param("unidadeId", String.valueOf(unidadeB.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].unidadeId").value(unidadeB.getId()))
                .andExpect(jsonPath("$[0].chaveCodigo").value("CH-AUD-02"));

        // Filtro por chaveId = chaveA
        mockMvc.perform(get("/api/chaves/historico").param("chaveId", String.valueOf(chaveA.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].acao").value("DEVOLUCAO"))
                .andExpect(jsonPath("$[1].acao").value("RETIRADA"));

        // Filtro combinado divergente: unidadeA + chaveB -> lista vazia
        mockMvc.perform(get("/api/chaves/historico")
                        .param("unidadeId", String.valueOf(unidadeA.getId()))
                        .param("chaveId", String.valueOf(chaveB.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("Fallback defensivo resolve chaveCodigo=#id e instrutorNome pelo UsuarioRepository quando ausentes")
    void fallbackDefensivoChaveCodigoEInstrutorNome() throws Exception {
        HistoricoChave orfao = new HistoricoChave(
                1L,
                999999L,
                null,
                unidadeA.getId(),
                "RETIRADA",
                "DISPONIVEL",
                "RETIRADA",
                instrutorA.getId(),
                null,
                "Operador Teste",
                null,
                Instant.now()
        );
        historicos.save(orfao);

        mockMvc.perform(get("/api/chaves/999999/historico"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].chaveCodigo").value("#999999"))
                .andExpect(jsonPath("$[0].salaNome").isEmpty())
                .andExpect(jsonPath("$[0].instrutorNome").value("Carlos Silva"));
    }

    private Unidade criarUnidade(Long id, String nome, String cep) {
        Unidade u = new Unidade();
        u.setId(id);
        u.setNome(nome);
        u.setCep(cep);
        u.setCidade("Brasilia/DF");
        u.setEndereco("SCS Quadra 1");
        return unidades.save(u);
    }

    private Sala criarSala(Long id, String nome, Long unidadeId) {
        Sala s = new Sala();
        s.setId(id);
        s.setNome(nome);
        s.setTipo("Laboratorio");
        s.setCapacidade(30);
        s.setAndar("1o Andar");
        s.setBloco("A");
        s.setUnidadeId(unidadeId);
        return salas.save(s);
    }

    private Usuario criarInstrutor(Long id, String nome, String email, Long unidadeId) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setNome(nome);
        u.setEmail(email);
        u.setSenha("$2a$10$abcdefghijklmnopqrstuvABCDEFGHIJKLMNOPQRSTUVWXYZ12345");
        u.setPerfil(Perfil.INSTRUTOR);
        u.setUnidadeId(unidadeId);
        return usuarios.save(u);
    }

    private Chave criarChave(Long id, String codigo, Long salaId, Long unidadeId) {
        Chave c = new Chave();
        c.setId(id);
        c.setCodigo(codigo);
        c.setSalaId(salaId);
        c.setAndar("1o Andar");
        c.setStatus(StatusChave.DISPONIVEL);
        c.setUnidadeId(unidadeId);
        return chaves.save(c);
    }
}
