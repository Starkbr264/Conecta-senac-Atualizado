package conecta.demo;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import conecta.demo.model.SincOperacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.StatusSolicitacao;
import conecta.demo.model.Usuario;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.repository.SincOperacaoRepository;
import conecta.demo.security.JwtService;
import conecta.demo.service.SeedService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-123456",
        "spring.datasource.url=jdbc:h2:mem:security-http;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class SecurityIdentityHttpTest {
    private static final String SECRET = "teste-seguro-com-pelo-menos-32-caracteres-123456";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private SeedService seed;
    @Autowired private SincOperacaoRepository operacoes;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SolicitacaoRepository solicitacoesRepo;

    @BeforeEach
    void semear() {
        seed.semear();
    }

    @Test
    void tokenAntigoSemUidRecebe401ESemEfeito() throws Exception {
        String token = tokenSemUid();

        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"http-sem-uid\",\"criados\":{\"unidades\":["
                                + "{\"id\":97101,\"nome\":\"Nao Deve Criar\",\"cep\":\"70000-001\","
                                + "\"cidade\":\"Brasilia\",\"endereco\":\"SCS Q.1\"}]}}"))
                .andExpect(status().isUnauthorized());

        assertTrue(operacoes.findById("http-sem-uid").isEmpty());
    }

    @Test
    void usuarioBNaoPodeOperarComUserIdDeA() throws Exception {
        String tokenB = jwt.gerar(2L, "coord.asanorte@senacdf.com", "COORDENADOR");

        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"http-b-versus-a\",\"userId\":1,"
                                + "\"criados\":{\"unidades\":[{\"id\":97102,\"nome\":\"Nao Deve Criar\","
                                + "\"cep\":\"70000-002\",\"cidade\":\"Brasilia\","
                                + "\"endereco\":\"SCS Q.2\"}]}}"))
                .andExpect(status().isForbidden());

        assertTrue(operacoes.findById("http-b-versus-a").isEmpty());
    }

    @Test
    void usuarioLegitimoRecebeSucessoEOperacaoFicaComSeuOwner() throws Exception {
        String tokenA = jwt.gerar(1L, "Senac_GDF@Hotmail.com", "ADMIN");

        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"http-legitimo\",\"userId\":1}"))
                .andExpect(status().isOk());

        SincOperacao salvo = operacoes.findById("http-legitimo").orElseThrow();
        assertEquals(1L, salvo.getUsuarioId());
    }

    @Test
    void headerXUsuarioIdNaoEscalaAIdentidadeDaSala() throws Exception {
        String tokenA = jwt.gerar(2L, "coord.asanorte@senacdf.com", "COORDENADOR");

        mockMvc.perform(put("/api/salas/5006")
                        .header("Authorization", "Bearer " + tokenA)
                        .header("X-Usuario-Id", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Tentativa indevida\",\"tipo\":\"Sala Comum\","
                                + "\"capacidade\":30,\"andar\":\"Terreo\",\"bloco\":\"A\","
                                + "\"unidadeId\":1002}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void usuarioInexistenteRecebe401ESemEfeitoNaSincronizacao() throws Exception {
        String token = jwt.gerar(999999L, "inexistente@edu.df.senac.br", "ADMIN");

        mockMvc.perform(post("/api/sinc")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operacaoId\":\"http-usuario-inexistente\",\"userId\":999999,"
                                + "\"criados\":{\"unidades\":[{\"id\":97103,\"nome\":\"Nao Deve Criar\","
                                + "\"cep\":\"70000-003\",\"cidade\":\"Brasilia\","
                                + "\"endereco\":\"SCS Q.3\"}]}}"))
                .andExpect(status().isUnauthorized());

        assertTrue(operacoes.findById("http-usuario-inexistente").isEmpty());
    }

    @Test
    void dadosComUsuarioInexistenteRecebe401() throws Exception {
        String token = jwt.gerar(999999L, "inexistente@edu.df.senac.br", "ADMIN");

        mockMvc.perform(get("/api/dados").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void dadosComUsuarioValidoRecebe200() throws Exception {
        String token = jwt.gerar(1L, "Senac_GDF@Hotmail.com", "ADMIN");

        mockMvc.perform(get("/api/dados").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void solicitacoesInstrutorHttpListaSomentePropriasENegaOutras() throws Exception {
        garantirSolicitacoesHttp();
        String token = jwt.gerar(13L, "katia.barros@senacdf.com", "INSTRUTOR");

        mockMvc.perform(get("/api/solicitacoes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(97150));
        mockMvc.perform(get("/api/solicitacoes").param("instrutorId", "14")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/solicitacoes/97150").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/solicitacoes/97151").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/solicitacoes/97152").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void solicitacoesCoordenadorERecepcaoHttpListamSomenteUnidade() throws Exception {
        garantirSolicitacoesHttp();
        String tokenCoordenador = jwt.gerar(2L, "coord.asanorte@senacdf.com", "COORDENADOR");
        String tokenRecepcao = jwt.gerar(33L, "recep.asanorte@senacdf.com", "RECEPCAO");

        for (String token : java.util.List.of(tokenCoordenador, tokenRecepcao)) {
            mockMvc.perform(get("/api/solicitacoes").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.containsInAnyOrder(97150, 97151)));
            mockMvc.perform(get("/api/solicitacoes").param("unidadeId", "1002")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/solicitacoes/97152").header("Authorization", "Bearer " + token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void solicitacoesAdminHttpListaGlobalEFiltraInstrutor() throws Exception {
        garantirSolicitacoesHttp();
        String token = jwt.gerar(1L, "Senac_GDF@Hotmail.com", "ADMIN");

        mockMvc.perform(get("/api/solicitacoes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.hasItem(97152)))
                .andExpect(jsonPath("$[*].id").value(org.hamcrest.Matchers.hasItem(10001)));
        mockMvc.perform(get("/api/solicitacoes").param("instrutorId", "13")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(97150));
        mockMvc.perform(get("/api/solicitacoes/97152").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private void garantirSolicitacoesHttp() {
        if (solicitacoesRepo.findById(97150L).isEmpty()) {
            solicitacoesRepo.saveAndFlush(solicitacaoHttp(97150L, 13L, 1001L, 5001L));
        }
        if (solicitacoesRepo.findById(97151L).isEmpty()) {
            solicitacoesRepo.saveAndFlush(solicitacaoHttp(97151L, 14L, 1001L, 5001L));
        }
        if (solicitacoesRepo.findById(97152L).isEmpty()) {
            solicitacoesRepo.saveAndFlush(solicitacaoHttp(97152L, 15L, 1002L, 5006L));
        }
    }

    private Solicitacao solicitacaoHttp(Long id, Long instrutorId, Long unidadeId, Long salaId) {
        Solicitacao solicitacao = new Solicitacao();
        solicitacao.setId(id);
        solicitacao.setSalaId(salaId);
        solicitacao.setInstrutorId(instrutorId);
        solicitacao.setUnidadeId(unidadeId);
        solicitacao.setData(LocalDate.of(2027, 9, 1));
        solicitacao.setDataInicio(LocalDate.of(2027, 9, 1));
        solicitacao.setDataFim(LocalDate.of(2027, 9, 1));
        solicitacao.setDiasSemana(Set.of("seg"));
        solicitacao.setTurnos(Set.of("Matutino"));
        solicitacao.setStatus(StatusSolicitacao.PENDENTE);
        solicitacao.setMotivo("Leitura HTTP de solicitacao");
        solicitacao.setCriadaEm(Instant.now());
        return solicitacao;
    }

    @Test
    void perfilAtualDoBancoRevogaAdminContidoNaClaim() throws Exception {
        Usuario usuario = usuarioTemporario(97130L, Perfil.COORDENADOR, 1L);
        usuarios.saveAndFlush(usuario);
        String token = jwt.gerar(usuario.getId(), "email-antigo@edu.df.senac.br", "ADMIN");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/usuarios")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void perfilAtualAdminConcedePermissaoMesmoComClaimAntiga() throws Exception {
        Usuario usuario = usuarioTemporario(97131L, Perfil.ADMIN, 1L);
        usuarios.saveAndFlush(usuario);
        String token = jwt.gerar(usuario.getId(), "email-antigo@edu.df.senac.br", "INSTRUTOR");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/usuarios")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    private Usuario usuarioTemporario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario de identidade " + id);
        usuario.setEmail("identidade." + id + "@edu.df.senac.br");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private String tokenSemUid() {
        Date agora = new Date();
        return Jwts.builder()
                .subject("Senac_GDF@Hotmail.com")
                .claim("perfil", "ADMIN")
                .issuedAt(agora)
                .expiration(new Date(agora.getTime() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
