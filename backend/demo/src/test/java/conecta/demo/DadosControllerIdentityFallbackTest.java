package conecta.demo;

import conecta.demo.controller.DadosController;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.DadosService;
import conecta.demo.service.UsuarioAtual;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DadosControllerIdentityFallbackTest {
    private UsuarioRepository usuarios;
    private DadosService dados;
    private DadosController controller;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        usuarios = mock(UsuarioRepository.class);
        dados = mock(DadosService.class);
        controller = new DadosController(dados, new UsuarioAtual(usuarios));
    }

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void dadosSemIdentidadeNaoRetornaSnapshotGlobal() {
        assertThrows(AcessoNegadoException.class, controller::dados);
        verify(dados, never()).banco();
        verify(dados, never()).banco(any(Usuario.class));
    }

    @Test
    void dadosComPerfilAusenteNaoRetornaSnapshotGlobal() {
        Usuario usuario = usuario(null, 1L);
        when(usuarios.findById(55L)).thenReturn(Optional.of(usuario));
        autenticar(55L, "ROLE_DESCONHECIDO");

        assertThrows(AcessoNegadoException.class, controller::dados);
        verify(dados, never()).banco();
        verify(dados, never()).banco(any(Usuario.class));
    }

    @Test
    void dadosComUsuarioSemUnidadeENaoAdminNaoRetornaSnapshotGlobal() {
        Usuario usuario = usuario(Perfil.COORDENADOR, null);
        when(usuarios.findById(55L)).thenReturn(Optional.of(usuario));
        autenticar(55L, "ROLE_COORDENADOR");

        assertThrows(AcessoNegadoException.class, controller::dados);
        verify(dados, never()).banco();
        verify(dados, never()).banco(any(Usuario.class));
    }

    private void autenticar(Long userId, String authority) {
        var autenticacao = new TestingAuthenticationToken(
                "autenticado@senac.test", "n/a", authority);
        autenticacao.setDetails(Map.of("userId", userId));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Usuario usuario(Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(55L);
        usuario.setNome("Usuario");
        usuario.setEmail("usuario@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }
}
