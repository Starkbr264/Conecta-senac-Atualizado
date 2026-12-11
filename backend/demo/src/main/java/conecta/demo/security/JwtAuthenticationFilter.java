package conecta.demo.security;

import conecta.demo.repository.UsuarioRepository;
import conecta.demo.model.Usuario;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filtro que extrai o JWT do header {@code Authorization: Bearer <token>}
 * e popula o {@link SecurityContextHolder} com a autenticacao do usuario.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwt;
    private final UsuarioRepository usuarios;

    public JwtAuthenticationFilter(JwtService jwt, UsuarioRepository usuarios) {
        this.jwt = jwt;
        this.usuarios = usuarios;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Long userId = jwt.exigirUserId(token);
                Usuario usuario = usuarios.findById(userId)
                        .orElseThrow(() -> new IllegalArgumentException("Usuario JWT inexistente"));
                if (usuario.getPerfil() == null || usuario.getEmail() == null
                        || usuario.getEmail().isBlank()) {
                    throw new IllegalArgumentException("Usuario JWT sem perfil ou email valido");
                }

                var authorities = java.util.List.of(new SimpleGrantedAuthority(
                        "ROLE_" + usuario.getPerfil().name().toUpperCase(Locale.ROOT)));
                var auth = new UsernamePasswordAuthenticationToken(usuario.getEmail(), null, authorities);
                Map<String, Object> details = new HashMap<>();
                details.put("userId", userId);
                details.put("perfil", usuario.getPerfil());
                details.put("unidadeId", usuario.getUnidadeId());
                auth.setDetails(details);
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception e) {
                // Token invalido ou expirado — segue sem autenticacao (401 sera retornado pelo SecurityFilterChain)
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }
}
