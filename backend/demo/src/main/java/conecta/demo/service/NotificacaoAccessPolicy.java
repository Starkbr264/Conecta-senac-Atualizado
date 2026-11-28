package conecta.demo.service;

import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import org.springframework.stereotype.Component;

/**
 * Regras centrais de visibilidade e leitura individual de notificacoes.
 *
 * <p>O acesso administrativo e separado da autorizacao de marcar como lida:
 * ADMIN pode inspecionar o conjunto global, mas so registra leitura quando
 * tambem e o destinatario efetivo.
 */
@Component
public class NotificacaoAccessPolicy {

    public boolean podeVisualizar(Usuario usuario, Notificacao notificacao) {
        if (usuario == null || notificacao == null) return false;
        if (usuario.getPerfil() == Perfil.ADMIN) return true;
        if (notificacao.getParaId() != null) {
            return usuario.getId().equals(notificacao.getParaId());
        }
        if (notificacao.getParaPerfil() == null || notificacao.getUnidadeId() == null) {
            return false;
        }
        return perfilCompativel(usuario.getPerfil(), notificacao.getParaPerfil())
                && usuario.getUnidadeId().equals(notificacao.getUnidadeId());
    }

    public boolean podeMarcarComoLida(Usuario usuario, Notificacao notificacao) {
        if (usuario == null || notificacao == null) return false;
        if (notificacao.getParaId() != null) {
            return usuario.getId().equals(notificacao.getParaId());
        }
        return notificacao.getParaPerfil() != null
                && notificacao.getUnidadeId() != null
                && perfilCompativel(usuario.getPerfil(), notificacao.getParaPerfil())
                && usuario.getUnidadeId().equals(notificacao.getUnidadeId());
    }

    public boolean podeCriar(Usuario usuario, Notificacao notificacao) {
        if (usuario == null || notificacao == null) return false;
        if (usuario.getPerfil() == Perfil.ADMIN) return true;
        return unidadeCompativel(usuario, notificacao);
    }

    public boolean podeAlterar(Usuario usuario, Notificacao antes, Notificacao depois) {
        if (usuario == null || antes == null || depois == null) return false;
        if (usuario.getPerfil() == Perfil.ADMIN) return true;
        return unidadeCompativel(usuario, antes) && unidadeCompativel(usuario, depois);
    }

    public boolean podeRemover(Usuario usuario, Notificacao notificacao) {
        if (usuario == null || notificacao == null) return false;
        return usuario.getPerfil() == Perfil.ADMIN || unidadeCompativel(usuario, notificacao);
    }

    private boolean unidadeCompativel(Usuario usuario, Notificacao notificacao) {
        return usuario.getUnidadeId() != null
                && notificacao.getUnidadeId() != null
                && usuario.getUnidadeId().equals(notificacao.getUnidadeId());
    }

    private boolean perfilCompativel(Perfil perfil, String paraPerfil) {
        return perfil != null && perfil.name().equalsIgnoreCase(paraPerfil.trim());
    }
}
