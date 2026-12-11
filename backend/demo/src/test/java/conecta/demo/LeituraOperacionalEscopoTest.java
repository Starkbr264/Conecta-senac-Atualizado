package conecta.demo;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Chave;
import conecta.demo.model.Perfil;
import conecta.demo.model.Reserva;
import conecta.demo.model.Sala;
import conecta.demo.model.Turma;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.ChaveService;
import conecta.demo.service.ReservaService;
import conecta.demo.service.SalaService;
import conecta.demo.service.TurmaService;
import conecta.demo.service.UsuarioAtual;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LeituraOperacionalEscopoTest {
    private static final Long UNIDADE_PROPRIA = 1L;
    private static final Long OUTRA_UNIDADE = 2L;
    private static final Long USUARIO_ID = 55L;
    private static final Perfil[] NAO_ADMIN = {
            Perfil.COORDENADOR, Perfil.INSTRUTOR, Perfil.RECEPCAO
    };

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void salaAdminListaGlobalEFiltraUnidade() {
        var fixture = salaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Sala propria = sala(10L, UNIDADE_PROPRIA);
        Sala foreign = sala(11L, OUTRA_UNIDADE);
        when(fixture.repository().findAll()).thenReturn(List.of(propria, foreign));

        assertEquals(2, fixture.service().listar(null).size());
        verify(fixture.repository()).findAll();
        verify(fixture.repository(), never()).findByUnidadeId(OUTRA_UNIDADE);

        clearInvocations(fixture.repository());
        when(fixture.repository().findByUnidadeId(OUTRA_UNIDADE)).thenReturn(List.of(foreign));
        assertEquals(List.of(foreign), fixture.service().listar(OUTRA_UNIDADE));
        verify(fixture.repository()).findByUnidadeId(OUTRA_UNIDADE);
        verify(fixture.repository(), never()).findAll();
    }

    @Test
    void turmaAdminListaGlobalEFiltraUnidade() {
        var fixture = turmaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Turma propria = turma(10L, UNIDADE_PROPRIA);
        Turma foreign = turma(11L, OUTRA_UNIDADE);
        when(fixture.repository().findAll()).thenReturn(List.of(propria, foreign));

        assertEquals(2, fixture.service().listar(null).size());
        verify(fixture.repository()).findAll();

        clearInvocations(fixture.repository());
        when(fixture.repository().findByUnidadeId(OUTRA_UNIDADE)).thenReturn(List.of(foreign));
        assertEquals(List.of(foreign), fixture.service().listar(OUTRA_UNIDADE));
        verify(fixture.repository()).findByUnidadeId(OUTRA_UNIDADE);
        verify(fixture.repository(), never()).findAll();
    }

    @Test
    void reservaAdminListaGlobalEFiltraUnidade() {
        var fixture = reservaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Reserva propria = reserva(10L, UNIDADE_PROPRIA);
        Reserva foreign = reserva(11L, OUTRA_UNIDADE);
        when(fixture.repository().findAll()).thenReturn(List.of(propria, foreign));

        assertEquals(2, fixture.service().listar(null).size());
        verify(fixture.repository()).findAll();

        clearInvocations(fixture.repository());
        when(fixture.repository().findByUnidadeId(OUTRA_UNIDADE)).thenReturn(List.of(foreign));
        assertEquals(List.of(foreign), fixture.service().listar(OUTRA_UNIDADE));
        verify(fixture.repository()).findByUnidadeId(OUTRA_UNIDADE);
        verify(fixture.repository(), never()).findAll();
    }

    @Test
    void chaveAdminListaGlobalEFiltraUnidade() {
        var fixture = chaveServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Chave propria = chave(10L, UNIDADE_PROPRIA);
        Chave foreign = chave(11L, OUTRA_UNIDADE);
        when(fixture.repository().findAll()).thenReturn(List.of(propria, foreign));

        assertEquals(2, fixture.service().listar(null).size());
        verify(fixture.repository()).findAll();

        clearInvocations(fixture.repository());
        when(fixture.repository().findByUnidadeId(OUTRA_UNIDADE)).thenReturn(List.of(foreign));
        assertEquals(List.of(foreign), fixture.service().listar(OUTRA_UNIDADE));
        verify(fixture.repository()).findByUnidadeId(OUTRA_UNIDADE);
        verify(fixture.repository(), never()).findAll();
    }

    @Test
    void salaNaoAdminListaSomentePropriaUnidadeENegaOutra() {
        for (Perfil perfil : NAO_ADMIN) {
            var fixture = salaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            Sala propria = sala(10L, UNIDADE_PROPRIA);
            when(fixture.repository().findByUnidadeId(UNIDADE_PROPRIA)).thenReturn(List.of(propria));

            assertEquals(List.of(propria), fixture.service().listar(null));
            assertEquals(List.of(propria), fixture.service().listar(UNIDADE_PROPRIA));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(OUTRA_UNIDADE));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(999L));

            verify(fixture.repository(), times(2)).findByUnidadeId(UNIDADE_PROPRIA);
            verify(fixture.repository(), never()).findAll();
            verify(fixture.repository(), never()).findByUnidadeId(OUTRA_UNIDADE);
        }
    }

    @Test
    void turmaNaoAdminListaSomentePropriaUnidadeENegaOutra() {
        for (Perfil perfil : NAO_ADMIN) {
            var fixture = turmaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            Turma propria = turma(10L, UNIDADE_PROPRIA);
            when(fixture.repository().findByUnidadeId(UNIDADE_PROPRIA)).thenReturn(List.of(propria));

            assertEquals(List.of(propria), fixture.service().listar(null));
            assertEquals(List.of(propria), fixture.service().listar(UNIDADE_PROPRIA));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(OUTRA_UNIDADE));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(999L));

            verify(fixture.repository(), times(2)).findByUnidadeId(UNIDADE_PROPRIA);
            verify(fixture.repository(), never()).findAll();
            verify(fixture.repository(), never()).findByUnidadeId(OUTRA_UNIDADE);
        }
    }

    @Test
    void reservaNaoAdminListaSomentePropriaUnidadeENegaOutra() {
        for (Perfil perfil : NAO_ADMIN) {
            var fixture = reservaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            Reserva propria = reserva(10L, UNIDADE_PROPRIA);
            when(fixture.repository().findByUnidadeId(UNIDADE_PROPRIA)).thenReturn(List.of(propria));

            assertEquals(List.of(propria), fixture.service().listar(null));
            assertEquals(List.of(propria), fixture.service().listar(UNIDADE_PROPRIA));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(OUTRA_UNIDADE));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(999L));

            verify(fixture.repository(), times(2)).findByUnidadeId(UNIDADE_PROPRIA);
            verify(fixture.repository(), never()).findAll();
            verify(fixture.repository(), never()).findByUnidadeId(OUTRA_UNIDADE);
        }
    }

    @Test
    void chaveNaoAdminListaSomentePropriaUnidadeENegaOutra() {
        for (Perfil perfil : NAO_ADMIN) {
            var fixture = chaveServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            Chave propria = chave(10L, UNIDADE_PROPRIA);
            when(fixture.repository().findByUnidadeId(UNIDADE_PROPRIA)).thenReturn(List.of(propria));

            assertEquals(List.of(propria), fixture.service().listar(null));
            assertEquals(List.of(propria), fixture.service().listar(UNIDADE_PROPRIA));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(OUTRA_UNIDADE));
            assertThrows(AcessoNegadoException.class, () -> fixture.service().listar(999L));

            verify(fixture.repository(), times(2)).findByUnidadeId(UNIDADE_PROPRIA);
            verify(fixture.repository(), never()).findAll();
            verify(fixture.repository(), never()).findByUnidadeId(OUTRA_UNIDADE);
        }
    }

    @Test
    void salaBuscaIndividualRespeitaUnidade() {
        var adminFixture = salaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Sala foreign = sala(11L, OUTRA_UNIDADE);
        when(adminFixture.repository().findById(11L)).thenReturn(Optional.of(foreign));
        assertEquals(foreign, adminFixture.service().buscar(11L));

        for (Perfil perfil : NAO_ADMIN) {
            var fixture = salaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            when(fixture.repository().findById(10L)).thenReturn(Optional.of(sala(10L, UNIDADE_PROPRIA)));
            when(fixture.repository().findById(11L)).thenReturn(Optional.of(sala(11L, OUTRA_UNIDADE)));
            when(fixture.repository().findById(999L)).thenReturn(Optional.empty());

            assertEquals(10L, fixture.service().buscar(10L).getId());
            assertThrows(AcessoNegadoException.class, () -> fixture.service().buscar(11L));
            assertThrows(RecursoNaoEncontradoException.class, () -> fixture.service().buscar(999L));
        }
    }

    @Test
    void turmaBuscaIndividualRespeitaUnidade() {
        var adminFixture = turmaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Turma foreign = turma(11L, OUTRA_UNIDADE);
        when(adminFixture.repository().findById(11L)).thenReturn(Optional.of(foreign));
        assertEquals(foreign, adminFixture.service().buscar(11L));

        for (Perfil perfil : NAO_ADMIN) {
            var fixture = turmaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            when(fixture.repository().findById(10L)).thenReturn(Optional.of(turma(10L, UNIDADE_PROPRIA)));
            when(fixture.repository().findById(11L)).thenReturn(Optional.of(turma(11L, OUTRA_UNIDADE)));
            when(fixture.repository().findById(999L)).thenReturn(Optional.empty());

            assertEquals(10L, fixture.service().buscar(10L).getId());
            assertThrows(AcessoNegadoException.class, () -> fixture.service().buscar(11L));
            assertThrows(RecursoNaoEncontradoException.class, () -> fixture.service().buscar(999L));
        }
    }

    @Test
    void reservaBuscaIndividualRespeitaUnidade() {
        var adminFixture = reservaServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Reserva foreign = reserva(11L, OUTRA_UNIDADE);
        when(adminFixture.repository().findById(11L)).thenReturn(Optional.of(foreign));
        assertEquals(foreign, adminFixture.service().buscar(11L));

        for (Perfil perfil : NAO_ADMIN) {
            var fixture = reservaServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            when(fixture.repository().findById(10L)).thenReturn(Optional.of(reserva(10L, UNIDADE_PROPRIA)));
            when(fixture.repository().findById(11L)).thenReturn(Optional.of(reserva(11L, OUTRA_UNIDADE)));
            when(fixture.repository().findById(999L)).thenReturn(Optional.empty());

            assertEquals(10L, fixture.service().buscar(10L).getId());
            assertThrows(AcessoNegadoException.class, () -> fixture.service().buscar(11L));
            assertThrows(RecursoNaoEncontradoException.class, () -> fixture.service().buscar(999L));
        }
    }

    @Test
    void chaveBuscaIndividualRespeitaUnidade() {
        var adminFixture = chaveServiceCom(usuario(Perfil.ADMIN, UNIDADE_PROPRIA));
        Chave foreign = chave(11L, OUTRA_UNIDADE);
        when(adminFixture.repository().findById(11L)).thenReturn(Optional.of(foreign));
        assertEquals(foreign, adminFixture.service().buscar(11L));

        for (Perfil perfil : NAO_ADMIN) {
            var fixture = chaveServiceCom(usuario(perfil, UNIDADE_PROPRIA));
            when(fixture.repository().findById(10L)).thenReturn(Optional.of(chave(10L, UNIDADE_PROPRIA)));
            when(fixture.repository().findById(11L)).thenReturn(Optional.of(chave(11L, OUTRA_UNIDADE)));
            when(fixture.repository().findById(999L)).thenReturn(Optional.empty());

            assertEquals(10L, fixture.service().buscar(10L).getId());
            assertThrows(AcessoNegadoException.class, () -> fixture.service().buscar(11L));
            assertThrows(RecursoNaoEncontradoException.class, () -> fixture.service().buscar(999L));
        }
    }

    @Test
    void naoAdminSemUnidadeENegadoNasQuatroEntidades() {
        for (Perfil perfil : NAO_ADMIN) {
            Usuario semUnidade = usuario(perfil, null);

            var salaFixture = salaServiceCom(semUnidade);
            when(salaFixture.repository().findById(10L)).thenReturn(Optional.of(sala(10L, UNIDADE_PROPRIA)));
            assertThrows(AcessoNegadoException.class, () -> salaFixture.service().listar(null));
            assertThrows(AcessoNegadoException.class, () -> salaFixture.service().listar(UNIDADE_PROPRIA));
            assertThrows(AcessoNegadoException.class, () -> salaFixture.service().buscar(10L));
            verify(salaFixture.repository(), never()).findAll();
            verify(salaFixture.repository(), never()).findByUnidadeId(UNIDADE_PROPRIA);

            var turmaFixture = turmaServiceCom(semUnidade);
            when(turmaFixture.repository().findById(10L)).thenReturn(Optional.of(turma(10L, UNIDADE_PROPRIA)));
            assertThrows(AcessoNegadoException.class, () -> turmaFixture.service().listar(null));
            assertThrows(AcessoNegadoException.class, () -> turmaFixture.service().buscar(10L));
            verify(turmaFixture.repository(), never()).findAll();
            verify(turmaFixture.repository(), never()).findByUnidadeId(UNIDADE_PROPRIA);

            var reservaFixture = reservaServiceCom(semUnidade);
            when(reservaFixture.repository().findById(10L)).thenReturn(Optional.of(reserva(10L, UNIDADE_PROPRIA)));
            assertThrows(AcessoNegadoException.class, () -> reservaFixture.service().listar(null));
            assertThrows(AcessoNegadoException.class, () -> reservaFixture.service().buscar(10L));
            verify(reservaFixture.repository(), never()).findAll();
            verify(reservaFixture.repository(), never()).findByUnidadeId(UNIDADE_PROPRIA);

            var chaveFixture = chaveServiceCom(semUnidade);
            when(chaveFixture.repository().findById(10L)).thenReturn(Optional.of(chave(10L, UNIDADE_PROPRIA)));
            assertThrows(AcessoNegadoException.class, () -> chaveFixture.service().listar(null));
            assertThrows(AcessoNegadoException.class, () -> chaveFixture.service().buscar(10L));
            verify(chaveFixture.repository(), never()).findAll();
            verify(chaveFixture.repository(), never()).findByUnidadeId(UNIDADE_PROPRIA);
        }
    }

    private record SalaFixture(SalaService service, SalaRepository repository) {}
    private record TurmaFixture(TurmaService service, TurmaRepository repository) {}
    private record ReservaFixture(ReservaService service, ReservaRepository repository) {}
    private record ChaveFixture(ChaveService service, ChaveRepository repository) {}

    private SalaFixture salaServiceCom(Usuario atual) {
        UsuarioRepository usuarios = usuariosCom(atual);
        SalaRepository repository = mock(SalaRepository.class);
        SalaService service = new SalaService(repository, null, usuarios, null, null, new UsuarioAtual(usuarios));
        return new SalaFixture(service, repository);
    }

    private TurmaFixture turmaServiceCom(Usuario atual) {
        UsuarioRepository usuarios = usuariosCom(atual);
        TurmaRepository repository = mock(TurmaRepository.class);
        TurmaService service = new TurmaService(repository, null, usuarios, null, new UsuarioAtual(usuarios));
        return new TurmaFixture(service, repository);
    }

    private ReservaFixture reservaServiceCom(Usuario atual) {
        UsuarioRepository usuarios = usuariosCom(atual);
        ReservaRepository repository = mock(ReservaRepository.class);
        ReservaService service = new ReservaService(repository, null, null, null, usuarios, new UsuarioAtual(usuarios));
        return new ReservaFixture(service, repository);
    }

    private ChaveFixture chaveServiceCom(Usuario atual) {
        UsuarioRepository usuarios = usuariosCom(atual);
        ChaveRepository repository = mock(ChaveRepository.class);
        ChaveService service = new ChaveService(repository, null, usuarios, null, new UsuarioAtual(usuarios));
        return new ChaveFixture(service, repository);
    }

    private UsuarioRepository usuariosCom(Usuario atual) {
        UsuarioRepository usuarios = mock(UsuarioRepository.class);
        when(usuarios.findById(atual.getId())).thenReturn(Optional.of(atual));
        autenticar(atual);
        return usuarios;
    }

    private void autenticar(Usuario usuario) {
        var autenticacao = new TestingAuthenticationToken(
                usuario.getEmail(), "n/a", "ROLE_" + usuario.getPerfil().name());
        autenticacao.setDetails(Map.of("userId", usuario.getId()));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    private Usuario usuario(Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(USUARIO_ID);
        usuario.setNome("Usuario de leitura");
        usuario.setEmail("leitura." + perfil.name().toLowerCase() + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private Sala sala(Long id, Long unidadeId) {
        Sala sala = new Sala();
        sala.setId(id);
        sala.setUnidadeId(unidadeId);
        return sala;
    }

    private Turma turma(Long id, Long unidadeId) {
        Turma turma = new Turma();
        turma.setId(id);
        turma.setUnidadeId(unidadeId);
        return turma;
    }

    private Reserva reserva(Long id, Long unidadeId) {
        Reserva reserva = new Reserva();
        reserva.setId(id);
        reserva.setUnidadeId(unidadeId);
        return reserva;
    }

    private Chave chave(Long id, Long unidadeId) {
        Chave chave = new Chave();
        chave.setId(id);
        chave.setUnidadeId(unidadeId);
        return chave;
    }
}
