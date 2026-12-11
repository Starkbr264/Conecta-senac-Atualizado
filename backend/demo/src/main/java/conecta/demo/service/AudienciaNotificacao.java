package conecta.demo.service;

import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.Notificacao;
import conecta.demo.model.Perfil;
import conecta.demo.model.Usuario;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Regra unica de audiencia para leitura de notificacoes.
 *
 * <p>Pessoais somente ao destinatario; coletivas somente com perfil e
 * unidade completos e coincidentes; demais combinacoes nao sao visiveis.
 */
@Component
public class AudienciaNotificacao {

    public List<Notificacao> filtrarParaUsuario(List<Notificacao> todas, Usuario atual) {
        return filtrarParaUsuario(todas, atual, false);
    }

    public List<Notificacao> filtrarParaUsuario(List<Notificacao> todas, Usuario atual,
                                                 boolean ordenarPorCriacao) {
        if (atual == null) {
            throw new AcessoNegadoException("Usuario autenticado nao encontrado");
        }
        exigirPerfil(atual);
        Comparator<Notificacao> ordenacao = Comparator.comparing(
                Notificacao::getCriadaEm,
                Comparator.nullsLast(Comparator.naturalOrder()));
        return todas.stream()
                .filter(n -> visivelPara(n, atual))
                .sorted(ordenarPorCriacao
                        ? ordenacao.reversed()
                        : Comparator.comparing(Notificacao::getId))
                .toList();
    }

    public boolean visivelPara(Notificacao notificacao, Usuario atual) {
        if (notificacao == null || atual == null || atual.getPerfil() == null) return false;
        if (notificacao.getParaId() != null) {
            return Objects.equals(notificacao.getParaId(), atual.getId());
        }
        return notificacao.getParaPerfil() != null
                && !notificacao.getParaPerfil().isBlank()
                && notificacao.getUnidadeId() != null
                && atual.getUnidadeId() != null
                && Objects.equals(notificacao.getUnidadeId(), atual.getUnidadeId())
                && mesmoPerfil(notificacao.getParaPerfil(), atual.getPerfil());
    }

    public boolean ehPessoalDoUsuario(Notificacao notificacao, Usuario atual) {
        return notificacao != null
                && atual != null
                && notificacao.getParaId() != null
                && Objects.equals(notificacao.getParaId(), atual.getId());
    }

    public void exigirPerfil(Usuario atual) {
        if (atual == null) {
            throw new AcessoNegadoException("Usuario autenticado nao encontrado");
        }
        if (atual.getPerfil() == null) {
            throw new AcessoNegadoException("Perfil nao autorizado para consultar notificacoes");
        }
    }

    private boolean mesmoPerfil(String paraPerfil, Perfil atual) {
        if (paraPerfil == null || atual == null) return false;
        String normalizado = paraPerfil.trim().toUpperCase(Locale.ROOT);
        return normalizado.equals(atual.name());
    }
}
