package conecta.demo;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.Solicitacao;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.SolicitacaoRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.security.JwtService;
import java.time.LocalDate;
import java.util.List;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RED da Etapa 2-C.9-C.1: a autoria da solicitacao REST deve derivar do ator
 * autenticado, e nao apenas da consistencia entre os IDs recebidos.
 */
@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-2c9c1",
        "spring.datasource.url=jdbc:h2:mem:rest-solicitacao-autoria-red;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class RestSolicitacaoAutoriaRedTest {

    private static final AtomicLong NEXT_FIXTURE = new AtomicLong(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private UnidadeRepository unidades;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SalaRepository salas;
    @Autowired private SolicitacaoRepository solicitacoes;
    @Autowired private NotificacaoRepository notificacoes;

    private Fixture f;

    @BeforeEach
    void prepararFixture() {
        long base = 930000L + NEXT_FIXTURE.getAndIncrement() * 1000L;
        Unidade unidadeA = unidade(base + 1, "2C9C Unidade A");
        Unidade unidadeB = unidade(base + 2, "2C9C Unidade B");
        unidades.saveAllAndFlush(List.of(unidadeA, unidadeB));

        Usuario instrutorA = usuario(base + 10, "instrutor.a." + base, Perfil.INSTRUTOR, unidadeA.getId());
        Usuario instrutorA2 = usuario(base + 11, "instrutor.a2." + base, Perfil.INSTRUTOR, unidadeA.getId());
        Usuario instrutorB = usuario(base + 12, "instrutor.b." + base, Perfil.INSTRUTOR, unidadeB.getId());
        Usuario coordenadorA = usuario(base + 13, "coord.a." + base, Perfil.COORDENADOR, unidadeA.getId());
        Usuario recepcaoA = usuario(base + 14, "recepcao.a." + base, Perfil.RECEPCAO, unidadeA.getId());
        Usuario admin = usuario(base + 15, "admin." + base, Perfil.ADMIN, unidadeA.getId());
        usuarios.saveAllAndFlush(List.of(instrutorA, instrutorA2, instrutorB, coordenadorA, recepcaoA, admin));

        Sala salaA = sala(base + 20, unidadeA.getId(), "Sala A");
        Sala salaB = sala(base + 21, unidadeB.getId(), "Sala B");
        salas.saveAllAndFlush(List.of(salaA, salaB));

        f = new Fixture(unidadeA, unidadeB, instrutorA, instrutorA2, instrutorB,
                coordenadorA, recepcaoA, admin, salaA, salaB);
    }

    @Test
    @DisplayName("instrutor nao cria solicitacao em nome de outro instrutor da mesma unidade")
    void instrutorNaoCriaEmNomeDeOutroDaMesmaUnidade() throws Exception {
                mockMvc.perform(post("/api/solicitacoes")
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(f.salaA.getId(), f.instrutorA2.getId(), f.unidadeA.getId())))
                .andExpect(result -> assertThat(result.getResponse().getStatus() >= 200
                        && result.getResponse().getStatus() < 300).isFalse());

        assertThat(solicitacoes.findAll())
                .noneMatch(s -> f.instrutorA2.getId().equals(s.getInstrutorId()));
        assertThat(notificacoes.findAll())
                .noneMatch(n -> f.unidadeA.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()));
    }

    @Test
    @DisplayName("instrutor nao cria solicitacao em nome de instrutor de outra unidade")
    void instrutorNaoCriaEmNomeDeOutroDeOutraUnidade() throws Exception {
                mockMvc.perform(post("/api/solicitacoes")
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(f.salaB.getId(), f.instrutorB.getId(), f.unidadeB.getId())))
                .andExpect(result -> assertThat(result.getResponse().getStatus() >= 200
                        && result.getResponse().getStatus() < 300).isFalse());

        assertThat(solicitacoes.findAll())
                .noneMatch(s -> f.instrutorB.getId().equals(s.getInstrutorId()));
        assertThat(notificacoes.findAll())
                .noneMatch(n -> f.unidadeB.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()));
    }

    @Test
    @DisplayName("instrutor cria solicitacao em seu proprio nome e unidade")
    void instrutorCriaEmSeuProprioNome() throws Exception {
        mockMvc.perform(post("/api/solicitacoes")
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(f.salaA.getId(), f.instrutorA.getId(), f.unidadeA.getId())))
                .andExpect(status().isCreated());

        assertThat(solicitacoes.findAll())
                .singleElement()
                .satisfies(s -> {
                    assertThat(s.getInstrutorId()).isEqualTo(f.instrutorA.getId());
                    assertThat(s.getUnidadeId()).isEqualTo(f.unidadeA.getId());
                });
        assertThat(notificacoes.findAll())
                .filteredOn(n -> f.unidadeA.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()))
                .hasSize(1);
    }

    @Test
    @DisplayName("instrutor nao contorna autoria com instrutor e sala inconsistentes")
    void instrutorNaoContornaAutoriaComCamposInconsistentes() throws Exception {
        mockMvc.perform(post("/api/solicitacoes")
                        .header("Authorization", bearer(f.instrutorA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(f.salaB.getId(), f.instrutorA.getId(), f.unidadeB.getId())))
                .andExpect(status().isConflict());

        assertThat(solicitacoes.findByUnidadeId(f.unidadeB.getId())).isEmpty();
        assertThat(notificacoes.findAll())
                .noneMatch(n -> f.unidadeB.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()));
    }

    @Test
    @DisplayName("coordenador e recepcao nao criam solicitacao pelo endpoint")
    void perfisNaoAutorizadosNaoCriamSolicitacao() throws Exception {
        for (Usuario ator : List.of(f.coordenadorA, f.recepcaoA)) {
            mockMvc.perform(post("/api/solicitacoes")
                            .header("Authorization", bearer(ator))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload(f.salaA.getId(), f.instrutorA.getId(), f.unidadeA.getId())))
                    .andExpect(status().isForbidden());
        }

        assertThat(solicitacoes.findByUnidadeId(f.unidadeA.getId())).isEmpty();
        assertThat(notificacoes.findAll())
                .noneMatch(n -> f.unidadeA.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()));
    }

    @Test
    @DisplayName("admin preserva criacao global sem coletiva de instrutor")
    void adminPreservaCriacaoGlobal() throws Exception {
        mockMvc.perform(post("/api/solicitacoes")
                        .header("Authorization", bearer(f.admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(f.salaB.getId(), f.instrutorB.getId(), f.unidadeB.getId())))
                .andExpect(status().isCreated());

        assertThat(solicitacoes.findByUnidadeId(f.unidadeB.getId()))
                .anySatisfy(s -> assertThat(s.getInstrutorId()).isEqualTo(f.instrutorB.getId()));
        assertThat(notificacoes.findAll())
                .noneMatch(n -> f.unidadeB.getId().equals(n.getUnidadeId())
                        && "Nova Solicitação de Sala".equals(n.getTitulo()));
    }

    private String bearer(Usuario usuario) {
        return "Bearer " + jwt.gerar(usuario.getId(), usuario.getEmail(), usuario.getPerfil().json());
    }

    private String payload(long salaId, long instrutorId, long unidadeId) {
        return "{\"salaId\":" + salaId + ",\"instrutorId\":" + instrutorId
                + ",\"turnos\":[\"Matutino\"],\"data\":\"2027-01-10\","
                + "\"dataInicio\":\"2027-01-10\",\"dataFim\":\"2027-01-10\","
                + "\"diasSemana\":[\"SEG\"],\"motivo\":\"Aula pratica\","
                + "\"unidadeId\":" + unidadeId + "}";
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

    private record Fixture(
            Unidade unidadeA,
            Unidade unidadeB,
            Usuario instrutorA,
            Usuario instrutorA2,
            Usuario instrutorB,
            Usuario coordenadorA,
            Usuario recepcaoA,
            Usuario admin,
            Sala salaA,
            Sala salaB) {
    }
}
