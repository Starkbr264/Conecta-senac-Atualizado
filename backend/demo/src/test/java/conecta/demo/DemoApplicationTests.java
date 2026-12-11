package conecta.demo;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.repository.UsuarioRepository;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(conecta.demo.config.TestSecurityConfig.class)
class DemoApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UsuarioRepository usuarios;

    @BeforeEach
    void autenticarAdminParaPrepararFixture() {
        Usuario admin = usuarios.findById(1L).orElseGet(Usuario::new);
        admin.setId(1L);
        admin.setNome("Administrador de teste");
        admin.setEmail("admin.fixture@senac.test");
        admin.setSenha("$2a$10$hash");
        admin.setPerfil(Perfil.ADMIN);
        admin.setUnidadeId(1001L);
        usuarios.saveAndFlush(admin);

        var autenticacao = new TestingAuthenticationToken(
                admin.getEmail(), "n/a", "ROLE_ADMIN");
        autenticacao.setDetails(Map.of("userId", admin.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void contextLoads() {
    }

    @Test
    void aprovarSolicitacaoCriaUmaReservaPorTurno() throws Exception {
        long unidadeId = criar("/api/unidades", "{\"nome\":\"Senac Asa Norte\",\"cep\":\"70000-000\",\"cidade\":\"Brasilia\",\"endereco\":\"SGAN\"}");
        long instrutorId = criar("/api/usuarios", "{\"nome\":\"Instrutor\",\"email\":\"instrutor@edu.df.senac.br\",\"senha\":\"senha1234\",\"perfil\":\"instrutor\",\"unidadeId\":" + unidadeId + "}");
        long salaId = criar("/api/salas", "{\"nome\":\"Laboratorio 1\",\"tipo\":\"Laboratorio\",\"capacidade\":25,\"andar\":\"Terreo\",\"bloco\":\"A\",\"turnosDisponiveis\":[\"Matutino\",\"Vespertino\"],\"unidadeId\":" + unidadeId + "}");
        long solicitacaoId = criar("/api/solicitacoes", "{\"salaId\":" + salaId + ",\"instrutorId\":" + instrutorId + ",\"turnos\":[\"Matutino\",\"Vespertino\"],\"data\":\"2027-09-01\",\"dataInicio\":\"2027-09-01\",\"dataFim\":\"2027-09-01\",\"diasSemana\":[\"ter\"],\"motivo\":\"Aula pratica\",\"unidadeId\":" + unidadeId + "}");

        long coordenadorId = criar("/api/usuarios", "{\"nome\":\"Coordenador\",\"email\":\"coord.resp@edu.df.senac.br\",\"senha\":\"senha1234\",\"perfil\":\"coordenador\",\"unidadeId\":" + unidadeId + "}");
        var autenticacao = new TestingAuthenticationToken(
                "coord.resp@edu.df.senac.br", "n/a", "ROLE_COORDENADOR");
        autenticacao.setDetails(Map.of("userId", coordenadorId));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);

        mockMvc.perform(post("/api/solicitacoes/{id}/resposta", solicitacaoId).contentType(MediaType.APPLICATION_JSON).content("{\"decisao\":\"aprovar\",\"resposta\":\"Aprovada\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("aprovada"));

        mockMvc.perform(get("/api/reservas").param("unidadeId", String.valueOf(unidadeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    private long criar(String url, String json) throws Exception {
        String resposta = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode body = objectMapper.readTree(resposta);
        return body.get("id").asLong();
    }

}
