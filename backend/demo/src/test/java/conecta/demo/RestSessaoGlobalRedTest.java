package conecta.demo;

import conecta.demo.model.Perfil;
import conecta.demo.model.Sessao;
import conecta.demo.model.Unidade;
import conecta.demo.model.Usuario;
import conecta.demo.repository.SessaoRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.security.JwtService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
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
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RED da Etapa 2-C.9-D.1.
 *
 * <p>A tabela Sessao representa um estado global legado (id=1), separado do
 * JWT. Enquanto esse contrato nao for corrigido, qualquer JWT valido consegue
 * sobrescrever ou limpar o registro compartilhado.</p>
 */
@SpringBootTest(properties = {
        "JWT_SECRET=teste-seguro-com-pelo-menos-32-caracteres-2c9d1",
        "spring.datasource.url=jdbc:h2:mem:rest-sessao-global-red;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
class RestSessaoGlobalRedTest {

    private static final AtomicLong NEXT_FIXTURE = new AtomicLong(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwt;
    @Autowired private UnidadeRepository unidades;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SessaoRepository sessoes;

    private Usuario usuarioA;
    private Usuario usuarioB;
    private Usuario coordenador;
    private Usuario admin;

    @BeforeEach
    void prepararFixture() {
        long base = 940000L + NEXT_FIXTURE.getAndIncrement() * 1000L;
        Unidade unidade = new Unidade();
        unidade.setId(base + 1);
        unidade.setNome("2C9D Unidade");
        unidade.setCep("70000-000");
        unidade.setCidade("Brasilia");
        unidade.setEndereco("Endereco de teste");
        unidades.saveAndFlush(unidade);

        usuarioA = usuario(base + 10, "sessao.a." + base, Perfil.INSTRUTOR, unidade.getId());
        usuarioB = usuario(base + 11, "sessao.b." + base, Perfil.RECEPCAO, unidade.getId());
        coordenador = usuario(base + 12, "sessao.coord." + base, Perfil.COORDENADOR, unidade.getId());
        admin = usuario(base + 13, "sessao.admin." + base, Perfil.ADMIN, unidade.getId());
        usuarios.saveAllAndFlush(List.of(usuarioA, usuarioB, coordenador, admin));
        sessoes.deleteAll();
        sessoes.flush();
    }

    @AfterEach
    void limparSessaoFixture() {
        sessoes.deleteAll();
        sessoes.flush();
    }

    @Test
    @DisplayName("usuario B nao sobrescreve sessao global criada por A")
    void usuarioBNaoSobrescreveSessaoGlobal() throws Exception {
        gravarComo(admin, "A");
        var resultado = mockMvc.perform(post("/api/sessao")
                        .header("Authorization", bearer(usuarioB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessao\":\"B\"}"))
                .andReturn();

        assertAll(
                () -> assertThat(resultado.getResponse().getStatus()).isEqualTo(403),
                () -> assertThat(sessaoPersistida()).isEqualTo("A")
        );
    }

    @Test
    @DisplayName("logout de B nao remove sessao global de A")
    void logoutDeBNaoRemoveSessaoDeA() throws Exception {
        gravarComo(admin, "A");
        var resultado = mockMvc.perform(post("/api/logout")
                        .header("Authorization", bearer(usuarioB)))
                .andReturn();

        assertAll(
                () -> assertThat(resultado.getResponse().getStatus()).isEqualTo(410),
                () -> assertThat(sessaoPersistida()).isEqualTo("A")
        );
    }

    @Test
    @DisplayName("logout global nao invalida o JWT de outro usuario")
    void logoutGlobalNaoInvalidaJwtDeOutroUsuario() throws Exception {
        gravarComo(admin, "A");
        mockMvc.perform(post("/api/logout")
                        .header("Authorization", bearer(usuarioB)))
                .andExpect(status().isGone());

        var consulta = mockMvc.perform(get("/api/salas")
                        .header("Authorization", bearer(usuarioA)))
                .andReturn();

        assertThat(consulta.getResponse().getStatus()).isEqualTo(200);
        assertThat(sessaoPersistida()).isEqualTo("A");
    }

    @Test
    @DisplayName("ADMIN pode alterar o estado global legado")
    void adminPodeAlterarEstadoGlobal() throws Exception {
        mockMvc.perform(post("/api/sessao")
                        .header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessao\":\"ADMIN\"}"))
                .andExpect(status().isOk());

        assertThat(sessaoPersistida()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("sem JWT nao altera sessao global")
    void semJwtNaoAlteraSessaoGlobal() throws Exception {
        gravarComo(admin, "A");
        mockMvc.perform(post("/api/sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessao\":\"FORJADA\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(sessaoPersistida()).isEqualTo("A");
    }

    @Test
    @DisplayName("ADMIN pode consultar o estado global")
    void adminPodeConsultarEstadoGlobal() throws Exception {
        gravarComo(admin, "ADMIN");

        mockMvc.perform(get("/api/sessao")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains("ADMIN"));
    }

    @Test
    @DisplayName("usuarios nao ADMIN nao consultam o estado global")
    void usuariosNaoAdminNaoConsultamEstadoGlobal() throws Exception {
        gravarComo(admin, "PRIVADO");

        for (Usuario usuario : List.of(usuarioA, usuarioB, coordenador)) {
            mockMvc.perform(get("/api/sessao")
                            .header("Authorization", bearer(usuario)))
                    .andExpect(status().isForbidden());
        }

        assertThat(sessaoPersistida()).isEqualTo("PRIVADO");
    }

    @Test
    @DisplayName("usuarios nao ADMIN nao alteram o estado global")
    void usuariosNaoAdminNaoAlteramEstadoGlobal() throws Exception {
        gravarComo(admin, "PRESERVADO");

        for (Usuario usuario : List.of(usuarioA, usuarioB, coordenador)) {
            mockMvc.perform(post("/api/sessao")
                            .header("Authorization", bearer(usuario))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sessao\":\"FORJADA\"}"))
                    .andExpect(status().isForbidden());
        }

        assertThat(sessaoPersistida()).isEqualTo("PRESERVADO");
    }

    @Test
    @DisplayName("ADMIN tambem recebe 410 no logout descontinuado")
    void adminRecebeGoneNoLogout() throws Exception {
        gravarComo(admin, "PRESERVADO");

        mockMvc.perform(post("/api/logout")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isGone());

        assertThat(sessaoPersistida()).isEqualTo("PRESERVADO");
    }

    @Test
    @DisplayName("sem JWT nao consulta o estado global")
    void semJwtNaoConsultaSessaoGlobal() throws Exception {
        gravarComo(admin, "PRIVADO");

        mockMvc.perform(get("/api/sessao"))
                .andExpect(status().isUnauthorized());

        assertThat(sessaoPersistida()).isEqualTo("PRIVADO");
    }

    private void gravarComo(Usuario usuario, String valor) throws Exception {
        mockMvc.perform(post("/api/sessao")
                        .header("Authorization", bearer(usuario))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessao\":\"" + valor + "\"}"))
                .andExpect(status().isOk());
    }

    private String sessaoPersistida() {
        return sessoes.findById(1L).map(Sessao::getUsuarioJson).orElse(null);
    }

    private String bearer(Usuario usuario) {
        return "Bearer " + jwt.gerar(usuario.getId(), usuario.getEmail(), usuario.getPerfil().json());
    }

    private Usuario usuario(long id, String email, Perfil perfil, long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome(email);
        usuario.setEmail(email + "@edu.df.senac.br");
        usuario.setSenha("Senha.Integracao.123");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }
}
