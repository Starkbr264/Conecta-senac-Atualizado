package conecta.demo.repository;

import conecta.demo.model.NotificacaoLeitura;
import conecta.demo.model.NotificacaoLeituraId;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificacaoLeituraRepository
        extends JpaRepository<NotificacaoLeitura, NotificacaoLeituraId>,
        NotificacaoLeituraRepositoryCustom {

    boolean existsByNotificacaoIdAndUsuarioId(Long notificacaoId, Long usuarioId);

    List<NotificacaoLeitura> findByUsuarioIdAndNotificacaoIdIn(
            Long usuarioId, Collection<Long> notificacaoIds);
}
