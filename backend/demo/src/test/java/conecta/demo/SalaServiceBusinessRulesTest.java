package conecta.demo;

import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.model.Perfil;
import conecta.demo.model.Sala;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ReservaRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.UnidadeRepository;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.service.SalaService;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SalaServiceBusinessRulesTest {
    @Mock SalaRepository salas;
    @Mock UnidadeRepository unidades;
    @Mock UsuarioRepository usuarios;
    @Mock ReservaRepository reservas;

    @BeforeEach
    void autenticarAdmin() {
        Usuario admin = new Usuario();
        admin.setId(1L);
        admin.setPerfil(Perfil.ADMIN);
        admin.setUnidadeId(1L);
        when(usuarios.findById(1L)).thenReturn(java.util.Optional.of(admin));

        var autenticacao = new TestingAuthenticationToken(
                "admin.fixture@senac.test", "n/a", "ROLE_ADMIN");
        autenticacao.setDetails(Map.of("userId", 1L));
        SecurityContextHolder.getContext().setAuthentication(autenticacao);
    }

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejeitaSalaSemTurnosDisponiveis() {
        Sala sala = new Sala();
        sala.setNome("Sala");
        sala.setTipo("Aula");
        sala.setCapacidade(20);
        sala.setUnidadeId(1L);
        when(unidades.existsById(1L)).thenReturn(true);

        SalaService service = new SalaService(salas, unidades, usuarios, reservas);
        assertThrows(RegraDeNegocioException.class, () -> service.criar(sala));
    }

    @Test
    void rejeitaExclusaoDeSalaComReserva() {
        Sala sala = new Sala();
        sala.setId(1L);
        sala.setUnidadeId(1L);
        when(salas.findById(1L)).thenReturn(java.util.Optional.of(sala));
        when(reservas.existsBySalaId(1L)).thenReturn(true);

        SalaService service = new SalaService(salas, unidades, usuarios, reservas);
        assertThrows(RegraDeNegocioException.class, () -> service.excluir(1L));
        verify(salas, never()).delete(sala);
    }
}
