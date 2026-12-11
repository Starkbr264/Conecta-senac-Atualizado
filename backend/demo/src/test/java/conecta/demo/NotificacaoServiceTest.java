package conecta.demo;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.repository.NotificacaoRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.NotificacaoService;
import conecta.demo.service.UsuarioAtual;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificacaoServiceTest {
    private NotificacaoRepository notificacoesRepository;
    private UsuarioRepository usuarios;
    private NotificacaoService service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        notificacoesRepository = mock(NotificacaoRepository.class);
        usuarios = mock(UsuarioRepository.class);
        service = new NotificacaoService(notificacoesRepository, new UsuarioAtual(usuarios));
    }

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listarSemIdentidadeENegadoSemConsultarRepositorio() {
        assertThrows(AcessoNegadoException.class, () -> service.listar(null));
        verify(notificacoesRepository, never()).findAll();
        verify(notificacoesRepository, never()).findByParaIdOrderByCriadaEmDesc(any());
    }

    @Test
    void listarComPerfilNuloENegadoSemConsultarRepositorio() {
        autenticarComo(usuario(7L, null, 2L));

        assertThrows(AcessoNegadoException.class, () -> service.listar(null));
        verify(notificacoesRepository, never()).findAll();
        verify(notificacoesRepository, never()).findByParaIdOrderByCriadaEmDesc(any());
    }

    @Test
    void listarSemFiltroRetornaSomentePessoaisEColetivasAutorizadas() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));
        when(notificacoesRepository.findAll()).thenReturn(fixtureCompleto());

        List<Notificacao> resultado = service.listar(null);

        assertEquals(List.of(6L, 1L), ids(resultado));
    }

    @Test
    void listarComParaIdProprioNaoAmpliaAcesso() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));
        when(notificacoesRepository.findAll()).thenReturn(fixtureCompleto());

        List<Notificacao> resultado = service.listar(7L);

        assertEquals(List.of(6L, 1L), ids(resultado));
    }

    @Test
    void listarComParaIdDeTerceiroENegado() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));

        assertThrows(AcessoNegadoException.class, () -> service.listar(8L));
        verify(notificacoesRepository, never()).findAll();
        verify(notificacoesRepository, never()).findByParaIdOrderByCriadaEmDesc(any());
    }

    @Test
    void listarAdminNaoRecebePessoaisDeTerceiros() {
        autenticarComo(usuario(1L, Perfil.ADMIN, 1L));
        when(notificacoesRepository.findAll()).thenReturn(fixtureCompleto());

        List<Notificacao> resultado = service.listar(null);

        assertEquals(List.of(3L), ids(resultado));
    }

    @Test
    void listarUsuarioSemUnidadeRecebeSomentePessoais() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, null));
        when(notificacoesRepository.findAll()).thenReturn(fixtureCompleto());

        List<Notificacao> resultado = service.listar(null);

        assertEquals(List.of(1L), ids(resultado));
    }

    @Test
    void filtrarParaUsuarioSemPerfilENegado() {
        Usuario semPerfil = usuario(7L, null, 2L);
        assertThrows(AcessoNegadoException.class,
                () -> service.filtrarParaUsuario(fixtureCompleto(), semPerfil));
    }

    @Test
    void filtrarParaUsuarioNuloENegado() {
        assertThrows(AcessoNegadoException.class,
                () -> service.filtrarParaUsuario(fixtureCompleto(), null));
    }

    @Test
    void marcarLidaPessoalPropriaPersiste() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, null));
        Notificacao propria = notificacao(1L, "instrutor", 7L, 9L);
        when(notificacoesRepository.findById(1L)).thenReturn(Optional.of(propria));
        when(notificacoesRepository.save(any(Notificacao.class))).thenAnswer(inv -> inv.getArgument(0));

        Notificacao resultado = service.marcarLida(1L);

        assertTrue(resultado.isLida());
        verify(notificacoesRepository).save(propria);
    }

    @Test
    void marcarLidaTerceiroMesmaUnidadeENegadoSemPersistir() {
        autenticarComo(usuario(9L, Perfil.COORDENADOR, 2L));
        Notificacao deTerceiro = notificacao(2L, "coordenador", 8L, 2L);
        when(notificacoesRepository.findById(2L)).thenReturn(Optional.of(deTerceiro));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(2L));
        assertFalse(deTerceiro.isLida());
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaTerceiroOutraUnidadeENegadoSemPersistir() {
        autenticarComo(usuario(9L, Perfil.COORDENADOR, 2L));
        Notificacao deTerceiro = notificacao(3L, "coordenador", 8L, 1L);
        when(notificacoesRepository.findById(3L)).thenReturn(Optional.of(deTerceiro));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(3L));
        assertFalse(deTerceiro.isLida());
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaAdminNaoAlteraPessoalDeTerceiro() {
        autenticarComo(usuario(1L, Perfil.ADMIN, 1L));
        Notificacao deTerceiro = notificacao(2L, "coordenador", 8L, 2L);
        when(notificacoesRepository.findById(2L)).thenReturn(Optional.of(deTerceiro));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(2L));
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaColetivaENegadaSemPersistir() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));
        Notificacao coletiva = notificacao(6L, "coordenador", null, 2L);
        when(notificacoesRepository.findById(6L)).thenReturn(Optional.of(coletiva));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(6L));
        assertFalse(coletiva.isLida());
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaSemAudienciaENegadaSemPersistir() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));
        Notificacao semAudiencia = notificacao(9L, null, null, 2L);
        when(notificacoesRepository.findById(9L)).thenReturn(Optional.of(semAudiencia));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(9L));
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaInexistentePreserva404() {
        autenticarComo(usuario(7L, Perfil.COORDENADOR, 2L));
        when(notificacoesRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(RecursoNaoEncontradoException.class, () -> service.marcarLida(999L));
        verify(notificacoesRepository, never()).save(any());
    }

    @Test
    void marcarLidaSemIdentidadeENegadaSemPersistir() {
        Notificacao propria = notificacao(1L, "instrutor", 7L, 9L);
        when(notificacoesRepository.findById(1L)).thenReturn(Optional.of(propria));

        assertThrows(AcessoNegadoException.class, () -> service.marcarLida(1L));
        assertFalse(propria.isLida());
        verify(notificacoesRepository, never()).save(any());
    }

    private List<Notificacao> fixtureCompleto() {
        return List.of(
                notificacao(1L, "instrutor", 7L, 9L),          // pessoal própria, outra unidade/perfil
                notificacao(2L, "coordenador", 8L, 2L),       // pessoal de terceiro, mesma unidade
                notificacao(3L, "admin", 1L, 1L),             // pessoal do ADMIN
                notificacao(4L, "instrutor", null, 2L),       // coletiva de outro perfil
                notificacao(5L, "coordenador", null, 1L),     // coletiva de outra unidade
                notificacao(6L, "COORDENADOR", null, 2L),     // coletiva válida
                notificacao(7L, "coordenador", null, null),   // coletiva sem unidade
                notificacao(8L, null, null, 2L),              // somente unidade
                notificacao(9L, null, null, null)             // sem audiência
        );
    }

    private List<Long> ids(List<Notificacao> notificacoes) {
        return notificacoes.stream().map(Notificacao::getId).toList();
    }

    private void autenticarComo(Usuario usuario) {
        when(usuarios.findById(usuario.getId())).thenReturn(Optional.of(usuario));
        String authority = usuario.getPerfil() == null
                ? "ROLE_DESCONHECIDO"
                : "ROLE_" + usuario.getPerfil().name();
        var autenticacao = new TestingAuthenticationToken(
                "autenticado@senac.test", "n/a", authority);
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Usuario usuario(Long id, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario " + id);
        usuario.setEmail("usuario." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Notificacao notificacao(Long id, String paraPerfil, Long paraId, Long unidadeId) {
        Notificacao notificacao = new Notificacao();
        notificacao.setId(id);
        notificacao.setTipo("info");
        notificacao.setTitulo("Titulo " + id);
        notificacao.setMsg("Mensagem " + id);
        notificacao.setParaPerfil(paraPerfil);
        notificacao.setParaId(paraId);
        notificacao.setUnidadeId(unidadeId);
        notificacao.setLida(false);
        notificacao.setCriadaEm(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(id));
        return notificacao;
    }
}
