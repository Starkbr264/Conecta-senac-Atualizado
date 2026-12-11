package conecta.demo.service;

import conecta.demo.model.Usuario;
import conecta.demo.repository.UsuarioRepository;
import conecta.demo.model.Perfil;
import conecta.demo.exception.AcessoNegadoException;
import java.util.Objects;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Resolve o usuario real a partir do UID autenticado pelo JWT. */
@Component
public class UsuarioAtual {
    private final UsuarioRepository usuarios;

    public UsuarioAtual(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    public Optional<Usuario> buscar() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || "anonymousUser".equals(auth.getName()))
            return Optional.empty();
        if (auth.getDetails() instanceof java.util.Map<?, ?> details
                && details.get("userId") instanceof Number id) {
            return usuarios.findById(id.longValue());
        }
        // O e-mail e um atributo mutavel e nao funciona como fallback de identidade.
        return Optional.empty();
    }

    public Usuario obrigatorio() {
        return buscar().orElseThrow(() ->
                new AcessoNegadoException("Usuario autenticado nao encontrado"));
    }

    public Long id() {
        return obrigatorio().getId();
    }

    public Perfil perfil() {
        return obrigatorio().getPerfil();
    }

    public Long unidadeId() {
        return obrigatorio().getUnidadeId();
    }

    public boolean ehAdmin() {
        return Perfil.ADMIN == perfil();
    }

    /**
     * Resolve o escopo de leitura de registros operacionais.
     *
     * <p>ADMIN retorna vazio quando nenhuma unidade foi solicitada (escopo
     * global explicito) ou a unidade informada. Os demais perfis retornam
     * somente a propria unidade; um filtro de outra unidade ou a ausencia de
     * unidade do usuario resulta em negacao.</p>
     */
    public Optional<Long> escopoLeitura(Long unidadeSolicitada) {
        Usuario atual = obrigatorio();
        if (atual.getPerfil() == null)
            throw new AcessoNegadoException("Perfil nao autorizado para leitura");
        if (atual.getPerfil() == Perfil.ADMIN)
            return Optional.ofNullable(unidadeSolicitada);
        Long propria = atual.getUnidadeId();
        if (propria == null)
            throw new AcessoNegadoException("Usuario autenticado nao possui unidade");
        if (unidadeSolicitada != null && !unidadeSolicitada.equals(propria))
            throw new AcessoNegadoException("Acesso negado a outra unidade");
        return Optional.of(propria);
    }

    /** Exige que um registro consultado individualmente pertença ao escopo de leitura. */
    public void exigirLeituraNaUnidade(Long unidadeRegistro) {
        Usuario atual = obrigatorio();
        if (atual.getPerfil() == null)
            throw new AcessoNegadoException("Perfil nao autorizado para leitura");
        if (atual.getPerfil() == Perfil.ADMIN) return;
        Long propria = atual.getUnidadeId();
        if (propria == null)
            throw new AcessoNegadoException("Usuario autenticado nao possui unidade");
        if (!Objects.equals(propria, unidadeRegistro))
            throw new AcessoNegadoException("Acesso negado a outra unidade");
    }
}
