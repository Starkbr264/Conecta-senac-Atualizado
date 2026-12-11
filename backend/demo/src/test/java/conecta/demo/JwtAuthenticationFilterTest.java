package conecta.demo;

import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.security.JwtAuthenticationFilter;
import conecta.demo.security.JwtService;
import jakarta.servlet.FilterChain;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {
    private static final String SECRET = "12345678901234567890123456789012";

    @AfterEach
    void limparContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void usaPerfilEmailEUnidadeAtuaisDoUsuarioLocalizadoPeloUid() throws Exception {
        Usuario usuario = usuario(42L, "atual@edu.df.senac.br", Perfil.INSTRUTOR, 7L);
        UsuarioRepository usuarios = mock(UsuarioRepository.class);
        when(usuarios.findById(42L)).thenReturn(Optional.of(usuario));

        JwtService jwt = new JwtService(SECRET, 60_000);
        JwtAuthenticationFilter filtro = new JwtAuthenticationFilter(jwt, usuarios);
        MockHttpServletRequest request = requestComToken(jwt.gerar(
                42L, "antigo@edu.df.senac.br", "ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filtro.doFilter(request, response, chain);

        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        assertEquals("atual@edu.df.senac.br", autenticacao.getName());
        assertTrue(autenticacao.getAuthorities().stream()
                .anyMatch(a -> "ROLE_INSTRUTOR".equals(a.getAuthority())));
        assertTrue(autenticacao.getAuthorities().stream()
                .noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
        assertEquals(Map.of(
                "userId", 42L,
                "unidadeId", 7L,
                "perfil", Perfil.INSTRUTOR), autenticacao.getDetails());
        verify(usuarios).findById(42L);
        verify(chain).doFilter(request, response);
    }

    @Test
    void usuarioInexistenteNaoAutenticaMesmoComTokenValido() throws Exception {
        UsuarioRepository usuarios = mock(UsuarioRepository.class);
        when(usuarios.findById(42L)).thenReturn(Optional.empty());

        JwtService jwt = new JwtService(SECRET, 60_000);
        JwtAuthenticationFilter filtro = new JwtAuthenticationFilter(jwt, usuarios);
        MockHttpServletRequest request = requestComToken(jwt.gerar(
                42L, "qualquer@edu.df.senac.br", "ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filtro.doFilter(request, response, chain);

        assertTrue(SecurityContextHolder.getContext().getAuthentication() == null);
        verify(usuarios).findById(42L);
        verify(chain).doFilter(request, response);
    }

    private MockHttpServletRequest requestComToken(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    private Usuario usuario(Long id, String email, Perfil perfil, Long unidadeId) {
        Usuario usuario = new Usuario();
        usuario.setId(id);
        usuario.setNome("Usuario");
        usuario.setEmail(email);
        usuario.setSenha("hash");
        usuario.setPerfil(perfil);
        usuario.setUnidadeId(unidadeId);
        return usuario;
    }
}
