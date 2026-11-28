package conecta.demo.service;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Usuario;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Escopo de unidade do usuario autenticado.
 *
 * <p>O backend e a autoridade da unidade: o {@code unidadeId} vindo do cliente
 * nunca amplia permissao. A condicao de ADMIN segue a autoridade ja usada pelos
 * demais services (claim {@code perfil} do JWT / {@code SecurityContextHolder}),
 * enquanto a unidade efetiva de um nao-ADMIN vem do registro do usuario no
 * banco, que o cliente nao pode sobrescrever. Regras:
 *
 * <ul>
 *   <li><b>Sem contexto autenticado</b> (testes legados que constroem o service
 *       a mao, ou requisicoes sem SecurityContext): o comportamento anterior e
 *       preservado integralmente — nenhuma restricao e aplicada;</li>
 *   <li><b>ADMIN</b> mantem acesso global: o parametro de listagem e honrado e
 *       {@code null} continua significando "todas as unidades";</li>
 *   <li><b>Demais perfis</b> (COORDENADOR, INSTRUTOR, RECEPCAO): listagem sem
 *       {@code unidadeId} usa a propria unidade; pedir explicitamente a unidade
 *       de outra unidade, acessar registro de outra unidade ou gravar payload
 *       com unidade diferente da propria resulta em
 *       {@link AcessoNegadoException} (HTTP 403).</li>
 * </ul>
 */
@Component
public class EscopoUnidade {

    private final UsuarioAtual usuarioAtual;

    public EscopoUnidade(UsuarioAtual usuarioAtual) {
        this.usuarioAtual = usuarioAtual;
    }

    /** Usuario autenticado no banco, ou vazio quando nao ha contexto. */
    public Optional<Usuario> usuario() {
        return usuarioAtual == null ? Optional.empty() : usuarioAtual.buscar();
    }

    /** True quando nao ha autenticacao verificavel (caminho legado). */
    public boolean semContexto() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null || auth.getName() == null
                || "anonymousUser".equals(auth.getName());
    }

    /** True quando o usuario autenticado possui perfil ADMIN. */
    public boolean admin() {
        if (semContexto()) return false;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    /**
     * Unidade efetiva de uma listagem.
     *
     * @param unidadePedido unidade pedida pelo cliente ({@code null} = global)
     * @return a unidade a filtrar, ou {@code null} para "todas as unidades"
     * @throws AcessoNegadoException se um usuario que nao e ADMIN pede a
     *         unidade de outra unidade
     */
    public Long unidadeListagem(Long unidadePedido) {
        if (semContexto() || admin()) return unidadePedido;
        Usuario usuario = usuario().orElse(null);
        if (usuario == null) return unidadePedido;
        if (unidadePedido == null) return usuario.getUnidadeId();
        if (!usuario.getUnidadeId().equals(unidadePedido))
            throw new AcessoNegadoException("Acesso negado a outra unidade");
        return unidadePedido;
    }

    /**
     * Exige que a unidade de um registro ou de um payload seja a propria do
     * usuario autenticado. ADMIN e ausencia de contexto passam; unidade nula
     * e deixada para a validacao de negocio existente (que ja responde 409).
     *
     * @throws AcessoNegadoException se a unidade nao e a do usuario (HTTP 403)
     */
    public void exigirUnidade(Long unidadeRegistro) {
        if (unidadeRegistro == null) return;
        if (semContexto() || admin()) return;
        Usuario usuario = usuario().orElse(null);
        if (usuario == null) return;
        if (!unidadeRegistro.equals(usuario.getUnidadeId()))
            throw new AcessoNegadoException("Acesso negado a outra unidade");
    }

    /**
     * Restringe uma lista ja carregada a unidade do usuario autenticado.
     * ADMIN e ausencia de contexto devolvem a lista intacta.
     */
    public <T> List<T> restringirUnidade(List<T> itens, Function<T, Long> unidade) {
        if (semContexto() || admin()) return itens;
        Usuario usuario = usuario().orElse(null);
        if (usuario == null) return itens;
        return itens.stream()
                .filter(item -> usuario.getUnidadeId().equals(unidade.apply(item)))
                .toList();
    }
}