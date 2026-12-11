package conecta.demo;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.Usuario;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.DadosService;
import conecta.demo.service.SincService;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SincIdentityFallbackTest {
    private UsuarioRepository usuarios;
    private SalaRepository salas;
    private DadosService dados;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        usuarios = mock(UsuarioRepository.class);
        salas = mock(SalaRepository.class);
        dados = mock(DadosService.class);
        when(dados.banco()).thenReturn(Map.of("global", true));
        when(dados.banco(any(Usuario.class))).thenReturn(Map.of("escopo", true));
    }

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bancoVisivelSemIdentidadeNaoRetornaSnapshotGlobal() {
        SincService sinc = sincService();
        assertThrows(AcessoNegadoException.class,
                () -> ReflectionTestUtils.invokeMethod(sinc, "bancoVisivel"));
    }

    @Test
    void sincronizarSemIdentidadeENegado() {
        SincService sinc = sincService();
        assertThrows(AcessoNegadoException.class, () -> sinc.sincronizar(Map.of()));
    }

    @Test
    void validarUnidadeDoPayloadSemIdentidadeENegado() {
        SincService sinc = sincService();
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "salas", Map.of("id", 123L, "unidadeId", 1L)));
    }

    @Test
    void validarUnidadeDoPayloadComPerfilAusenteENegado() {
        Usuario semPerfil = usuario(55L, null, 1L);
        SincService sinc = sincComUsuario(semPerfil);
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "salas", Map.of("id", 123L, "unidadeId", 1L)));
    }

    @Test
    void validarUnidadeDoPayloadSemUnidadeNaoAutorizaPayloadSemUnidade() {
        Usuario coordenador = usuario(55L, Perfil.COORDENADOR, null);
        SincService sinc = sincComUsuario(coordenador);
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "salas", Map.of("id", 123L)));
    }

    @Test
    void validarUnidadeDoPayloadAdminSemUnidadeMantemEscopoGlobal() {
        Usuario admin = usuario(55L, Perfil.ADMIN, null);
        SincService sinc = sincComUsuario(admin);
        assertDoesNotThrow(() -> validarPayload(sinc, "salas", Map.of("id", 123L)));
    }

    @Test
    void validarUnidadeDoPayloadNotificacaoSemUnidadeDerivaDoDestinatarioDaMesmaUnidade() {
        Usuario coordenador = usuario(55L, Perfil.COORDENADOR, 1L);
        Usuario destinatario = usuario(56L, Perfil.INSTRUTOR, 1L);
        when(usuarios.findById(56L)).thenReturn(Optional.of(destinatario));
        SincService sinc = sincComUsuario(coordenador);
        assertDoesNotThrow(() -> validarPayload(
                sinc, "notificacoes", Map.of("id", 123L, "paraId", 56L)));
    }

    @Test
    void validarUnidadeDoPayloadNotificacaoSemUnidadeDestinatarioDeOutraUnidadeENegado() {
        Usuario coordenador = usuario(55L, Perfil.COORDENADOR, 1L);
        Usuario destinatario = usuario(56L, Perfil.INSTRUTOR, 2L);
        when(usuarios.findById(56L)).thenReturn(Optional.of(destinatario));
        SincService sinc = sincComUsuario(coordenador);
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "notificacoes", Map.of("id", 123L, "paraId", 56L)));
    }

    @Test
    void validarUnidadeDoPayloadNotificacaoSemUnidadeSemDestinatarioValidoENegado() {
        Usuario coordenador = usuario(55L, Perfil.COORDENADOR, 1L);
        when(usuarios.findById(999999L)).thenReturn(Optional.empty());
        SincService sinc = sincComUsuario(coordenador);
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "notificacoes", Map.of("id", 123L, "paraId", 999999L)));
        assertThrows(AcessoNegadoException.class, () -> validarPayload(
                sinc, "notificacoes", Map.of("id", 124L)));
    }

    @Test
    void validarUnidadeDoRegistroComPerfilAusenteENegado() {
        Usuario semPerfil = usuario(55L, null, 1L);
        SincService sinc = sincComUsuario(semPerfil);
        Sala sala = new Sala();
        sala.setId(10L);
        sala.setUnidadeId(1L);
        when(salas.findById(10L)).thenReturn(Optional.of(sala));

        assertThrows(AcessoNegadoException.class, () -> ReflectionTestUtils.invokeMethod(
                sinc, "validarUnidadeDoRegistro", "salas", 10L));
    }

    private void validarPayload(SincService sinc, String colecao, Map<String, Object> item) {
        ReflectionTestUtils.invokeMethod(sinc, "validarUnidadeDoPayload", colecao, item);
    }

    private SincService sincComUsuario(Usuario usuario) {
        when(usuarios.findById(usuario.getId())).thenReturn(Optional.of(usuario));
        String authority = usuario.getPerfil() == null
                ? "ROLE_DESCONHECIDO"
                : "ROLE_" + usuario.getPerfil().name();
        autenticar(usuario.getId(), authority);
        return sincService();
    }

    private SincService sincService() {
        return new SincService(usuarios, null, salas, null, null, null, null, null,
                null, null, dados, null, null, null, null, null, null, null, null);
    }

    private void autenticar(Long userId, String authority) {
        var autenticacao = new TestingAuthenticationToken(
                "autenticado@senac.test", "n/a", authority);
        autenticacao.setDetails(Map.of("userId", userId));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario de identidade");
        usuario.setEmail("identidade." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }
}
