package conecta.demo;

import conecta.demo.dto.SalaStatusResponse;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Reserva;
import conecta.demo.model.Sala;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.TurmaRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.SalaStatusService;
import conecta.demo.service.UsuarioAtual;
import conecta.demo.model.Perfil;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Regras do estado exibido por {@code GET /api/salas/status}.
 *
 * <p>Regressao do defeito "botao verde do mapa nao reage": o override manual
 * {@code statusManual = "livre"} era confundido com {@code Auto} (null) e a API
 * devolvia o calculo automatico, fazendo a interface descartar a selecao do
 * coordenador. Os cinco estados do override tem precedencia absoluta; somente
 * {@code statusManual} nulo devolve o controle ao calculo automatico.</p>
 */
@ExtendWith(MockitoExtension.class)
class SalaStatusServiceTest {

    @Mock
    private SalaRepository salas;

    @Mock
    private ReservaRepository reservas;

    @Mock
    private TurmaRepository turmas;

    @Mock
    private UsuarioRepository usuarios;

    private SalaStatusService service;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        UsuarioAtual usuarioAtual = new UsuarioAtual(usuarios);
        service = new SalaStatusService(salas, reservas, turmas, usuarioAtual);
        autenticarComo(usuario(99L, Perfil.COORDENADOR, 1L));
    }

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Override livre prevalece mesmo com reserva ativa na sala")
    void overrideLivrePrevaleceComReservaAtiva() {
        montarSalaComReserva("livre");

        List<SalaStatusResponse> resposta = service.listar(1L, hoje(), hoje(), null, null, null);

        assertEquals("livre", resposta.get(0).status(),
                "statusManual='livre' nao pode ser rebaixado para o calculo automatico");
        assertEquals("livre", resposta.get(0).statusAtual());
    }

    @Test
    @DisplayName("Sem override, sala com reserva ativa continua ocupada")
    void semOverrideSalaComReservaContinuaOcupada() {
        montarSalaComReserva(null);

        List<SalaStatusResponse> resposta = service.listar(1L, hoje(), hoje(), null, null, null);

        assertEquals("ocupada", resposta.get(0).status(),
                "reserva ativa sem override manual nunca pode ser apresentada como livre");
    }

    @Test
    @DisplayName("Sem override e sem reserva, sala fica livre (calculo automatico)")
    void semOverrideESemReservaSalaFicaLivre() {
        montarSala(null, List.of());

        List<SalaStatusResponse> resposta = service.listar(1L, hoje(), hoje(), null, null, null);

        assertEquals("livre", resposta.get(0).status());
    }

    @Test
    @DisplayName("Override livre sem reserva tambem e refletido pela API")
    void overrideLivreSemReservaERefletido() {
        montarSala("livre", List.of());

        List<SalaStatusResponse> resposta = service.listar(1L, hoje(), hoje(), null, null, null);

        assertEquals("livre", resposta.get(0).status());
        assertEquals("livre", resposta.get(0).statusAtual());
    }

    @Test
    @DisplayName("Os demais overrides manuais continuam com precedencia absoluta")
    void demaisOverridesManuaisContinuamComPrecedencia() {
        for (String status : List.of("ocupada", "iminente", "manutencao", "indisponivel")) {
            montarSalaComReserva(status);

            List<SalaStatusResponse> resposta = service.listar(1L, hoje(), hoje(), null, null, null);

            assertEquals(status, resposta.get(0).status(),
                    "override '" + status + "' deve ser respeitado");
        }
    }

    @Test
    @DisplayName("ADMIN consulta a unidade informada")
    void adminConsultaUnidadeInformada() {
        autenticarComo(usuario(98L, Perfil.ADMIN, 5L));
        montarSalaEm(2L);

        List<SalaStatusResponse> resposta = service.listar(2L, hoje(), hoje(), null, null, null);

        assertEquals(1, resposta.size());
        verify(salas).findByUnidadeId(2L);
        verify(salas, never()).findByUnidadeId(null);
    }

    @Test
    @DisplayName("ADMIN sem filtro preserva a propria unidade do contrato atual")
    void adminSemFiltroUsaUnidadeAtual() {
        autenticarComo(usuario(98L, Perfil.ADMIN, 7L));
        montarSalaEm(7L);

        List<SalaStatusResponse> resposta = service.listar(null, hoje(), hoje(), null, null, null);

        assertEquals(1, resposta.size());
        verify(salas).findByUnidadeId(7L);
        verify(salas, never()).findByUnidadeId(null);
    }

    @Test
    @DisplayName("COORDENADOR sem filtro usa exclusivamente a propria unidade")
    void coordenadorSemFiltroUsaUnidadeAtual() {
        montarSalaEm(1L);

        service.listar(null, hoje(), hoje(), null, null, null);

        verify(salas).findByUnidadeId(1L);
        verify(salas, never()).findByUnidadeId(null);
    }

    @Test
    @DisplayName("INSTRUTOR consulta a propria unidade")
    void instrutorConsultaUnidadeAtual() {
        autenticarComo(usuario(97L, Perfil.INSTRUTOR, 3L));
        montarSalaEm(3L);

        service.listar(3L, hoje(), hoje(), null, null, null);

        verify(salas).findByUnidadeId(3L);
        verify(salas, never()).findByUnidadeId(null);
    }

    @Test
    @DisplayName("RECEPCAO consulta a propria unidade")
    void recepcaoConsultaUnidadeAtual() {
        autenticarComo(usuario(96L, Perfil.RECEPCAO, 4L));
        montarSalaEm(4L);

        service.listar(null, hoje(), hoje(), null, null, null);

        verify(salas).findByUnidadeId(4L);
        verify(salas, never()).findByUnidadeId(null);
    }

    @Test
    @DisplayName("Nao-ADMIN que informa outra unidade e negado sem consultar o repositorio")
    void naoAdminOutraUnidadeNegadoSemConsultarRepositorio() {
        for (Perfil perfil : List.of(Perfil.COORDENADOR, Perfil.INSTRUTOR, Perfil.RECEPCAO)) {
            autenticarComo(usuario(90L, perfil, 1L));
            assertThrows(AcessoNegadoException.class,
                    () -> service.listar(2L, hoje(), hoje(), null, null, null));
        }
        verifyNoInteractions(salas);
    }

    @Test
    @DisplayName("Nao-ADMIN sem unidade e negado sem consultar o repositorio")
    void naoAdminSemUnidadeNegadoSemConsultarRepositorio() {
        autenticarComo(usuario(95L, Perfil.COORDENADOR, null));

        assertThrows(AcessoNegadoException.class,
                () -> service.listar(null, hoje(), hoje(), null, null, null));
        assertThrows(AcessoNegadoException.class,
                () -> service.listar(1L, hoje(), hoje(), null, null, null));
        verifyNoInteractions(salas);
    }

    @Test
    @DisplayName("Identidade ausente e negada sem consultar o repositorio")
    void identidadeAusenteNegadaSemConsultarRepositorio() {
        SecurityContextHolder.clearContext();

        assertThrows(AcessoNegadoException.class,
                () -> service.listar(1L, hoje(), hoje(), null, null, null));
        verifyNoInteractions(salas);
    }

    @Test
    @DisplayName("Usuario do token inexistente no banco e negado sem consultar o repositorio")
    void usuarioInexistenteNegadoSemConsultarRepositorio() {
        autenticar(999999L, "ROLE_ADMIN");
        when(usuarios.findById(999999L)).thenReturn(Optional.empty());

        assertThrows(AcessoNegadoException.class,
                () -> service.listar(1L, hoje(), hoje(), null, null, null));
        verifyNoInteractions(salas);
    }

    @Test
    @DisplayName("Perfil nulo e negado sem consultar o repositorio")
    void perfilNuloNegadoSemConsultarRepositorio() {
        autenticarComo(usuario(94L, null, 1L));

        assertThrows(AcessoNegadoException.class,
                () -> service.listar(1L, hoje(), hoje(), null, null, null));
        verifyNoInteractions(salas);
    }

    @Test
    @DisplayName("ADMIN sem unidade e sem filtro nao executa consulta com unidade nula")
    void adminSemUnidadeESemFiltroNegadoSemConsultarRepositorio() {
        autenticarComo(usuario(93L, Perfil.ADMIN, null));

        assertThrows(AcessoNegadoException.class,
                () -> service.listar(null, hoje(), hoje(), null, null, null));
        verifyNoInteractions(salas);
    }

    private void montarSalaEm(Long unidadeId) {
        Sala sala = new Sala();
        sala.setId(5001L);
        sala.setNome("Lab Informatica 01");
        sala.setUnidadeId(unidadeId);
        sala.setAtiva(true);
        sala.setStatusManual(null);
        sala.setMotivoManual("");
        sala.setManualPor("");
        when(salas.findByUnidadeId(unidadeId)).thenReturn(List.of(sala));
        when(reservas.findBySalaIdAndDataInicioLessThanEqualAndDataFimGreaterThanEqual(
                any(), any(), any())).thenReturn(List.of());
    }

    private void autenticarComo(Usuario usuario) {
        lenient().when(usuarios.findById(usuario.getId())).thenReturn(Optional.of(usuario));
        String authority = usuario.getPerfil() == null
                ? "ROLE_DESCONHECIDO"
                : "ROLE_" + usuario.getPerfil().name();
        autenticar(usuario.getId(), authority);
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
        usuario.setNome("Usuario de teste");
        usuario.setEmail("usuario." + id + "@senac.test");
        usuario.setSenha("$2a$10$hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }

    private LocalDate hoje() {
        return LocalDate.now();
    }

    private void montarSalaComReserva(String statusManual) {
        Reserva reserva = new Reserva();
        reserva.setId(7001L);
        reserva.setSalaId(5001L);
        reserva.setTurno("Matutino");
        reserva.setDataInicio(hoje().minusDays(7));
        reserva.setDataFim(hoje().plusDays(30));
        reserva.setUnidadeId(1L);
        reserva.setStatus("ATIVA");
        // Sem dias especificos: a reserva ocupa qualquer dia da janela.
        reserva.setDiasSemana(java.util.Set.of());
        montarSala(statusManual, List.of(reserva));
    }

    private void montarSala(String statusManual, List<Reserva> reservasDaSala) {
        Sala sala = new Sala();
        sala.setId(5001L);
        sala.setNome("Lab Informatica 01");
        sala.setUnidadeId(1L);
        sala.setAtiva(true);
        sala.setStatusManual(statusManual);
        sala.setMotivoManual("");
        sala.setManualPor("");

        when(salas.findByUnidadeId(1L)).thenReturn(List.of(sala));
        when(reservas.findBySalaIdAndDataInicioLessThanEqualAndDataFimGreaterThanEqual(
                any(), any(), any())).thenReturn(reservasDaSala);
    }
}
