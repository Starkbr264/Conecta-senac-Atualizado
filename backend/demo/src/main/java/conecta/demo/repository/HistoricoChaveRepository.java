package conecta.demo.repository;

import conecta.demo.model.HistoricoChave;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HistoricoChaveRepository extends JpaRepository<HistoricoChave, Long> {

    List<HistoricoChave> findAllByOrderByDataHoraDesc();

    List<HistoricoChave> findByUnidadeIdOrderByDataHoraDesc(Long unidadeId);

    List<HistoricoChave> findByChaveIdOrderByDataHoraDesc(Long chaveId);

    List<HistoricoChave> findByUnidadeIdAndChaveIdOrderByDataHoraDesc(Long unidadeId, Long chaveId);

}
