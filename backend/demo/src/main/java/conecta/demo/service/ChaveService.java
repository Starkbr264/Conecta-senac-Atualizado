package conecta.demo.service;

import conecta.demo.dto.HistoricoChaveResponse;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.model.Chave;
import conecta.demo.model.HistoricoChave;
import conecta.demo.model.Sala;
import conecta.demo.model.StatusChave;
import conecta.demo.model.Usuario;
import conecta.demo.repository.ChaveRepository;
import conecta.demo.repository.HistoricoChaveRepository;
import conecta.demo.repository.SalaRepository;
import conecta.demo.repository.UsuarioRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ChaveService {
    private final ChaveRepository chaves;
    private final SalaRepository salas;
    private final UsuarioRepository usuarios;
    private final HistoricoChaveRepository historicos;

    public ChaveService(ChaveRepository chaves, SalaRepository salas, UsuarioRepository usuarios,
                        HistoricoChaveRepository historicos) {
        this.chaves = chaves;
        this.salas = salas;
        this.usuarios = usuarios;
        this.historicos = historicos;
    }

    @Transactional(readOnly = true)
    public List<Chave> listar(Long unidadeId) {
        return unidadeId == null ? chaves.findAll() : chaves.findByUnidadeId(unidadeId);
    }

    @Transactional(readOnly = true)
    public Chave buscar(Long id) {
        return chaves.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Chave", id));
    }

    public Chave criar(Chave chave) {
        validar(chave);
        chave.setId(proximoId());
        return chaves.save(chave);
    }

    private Long proximoId() {
        return chaves.findAll().stream().mapToLong(Chave::getId).max().orElse(0L) + 1;
    }

    private Long proximoHistoricoId() {
        return historicos.findAll().stream().mapToLong(HistoricoChave::getId).max().orElse(0L) + 1;
    }

    public Chave atualizar(Long id, Chave entrada) {
        Chave atual = buscar(id);
        validar(entrada);
        atual.setCodigo(entrada.getCodigo());
        atual.setSalaId(entrada.getSalaId());
        atual.setAndar(entrada.getAndar());
        atual.setUnidadeId(entrada.getUnidadeId());
        return chaves.save(atual);
    }

    public Chave retirar(Long id, Long instrutorId) {
        return retirar(id, instrutorId, null, null);
    }

    public Chave retirar(Long id, Long instrutorId, String operadorRecepcao, String observacao) {
        Chave chave = buscar(id);
        if (chave.getStatus() == StatusChave.RETIRADA)
            throw new RegraDeNegocioException("A chave ja esta retirada");
        Usuario instrutor = usuarios.findById(instrutorId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Instrutor", instrutorId));

        StatusChave statusAnterior = chave.getStatus() != null ? chave.getStatus() : StatusChave.DISPONIVEL;
        Instant agora = Instant.now();

        chave.setStatus(StatusChave.RETIRADA);
        chave.setInstrutorId(instrutorId);
        chave.setPegaEm(agora);
        Chave salva = chaves.save(chave);

        HistoricoChave registro = new HistoricoChave();
        registro.setId(proximoHistoricoId());
        registro.setChaveId(salva.getId());
        registro.setSalaId(salva.getSalaId());
        registro.setUnidadeId(salva.getUnidadeId());
        registro.setAcao("RETIRADA");
        registro.setStatusAnterior(statusAnterior.name());
        registro.setStatusNovo(salva.getStatus().name());
        registro.setInstrutorId(instrutorId);
        registro.setInstrutorNome(instrutor.getNome());
        registro.setOperadorRecepcao(normalizarTexto(operadorRecepcao));
        registro.setObservacao(normalizarTexto(observacao));
        registro.setDataHora(agora);
        historicos.save(registro);

        return salva;
    }

    public Chave devolver(Long id) {
        return devolver(id, null, null);
    }

    public Chave devolver(Long id, String operadorRecepcao, String observacao) {
        Chave chave = buscar(id);
        Long instrutorAnteriorId = chave.getInstrutorId();
        StatusChave statusAnterior = chave.getStatus() != null ? chave.getStatus() : StatusChave.DISPONIVEL;
        String instrutorNome = instrutorAnteriorId == null
                ? null
                : usuarios.findById(instrutorAnteriorId).map(Usuario::getNome).orElse(null);

        chave.setStatus(StatusChave.DISPONIVEL);
        chave.setInstrutorId(null);
        chave.setPegaEm(null);
        Chave salva = chaves.save(chave);

        HistoricoChave registro = new HistoricoChave();
        registro.setId(proximoHistoricoId());
        registro.setChaveId(salva.getId());
        registro.setSalaId(salva.getSalaId());
        registro.setUnidadeId(salva.getUnidadeId());
        registro.setAcao("DEVOLUCAO");
        registro.setStatusAnterior(statusAnterior.name());
        registro.setStatusNovo(salva.getStatus().name());
        registro.setInstrutorId(instrutorAnteriorId);
        registro.setInstrutorNome(instrutorNome);
        registro.setOperadorRecepcao(normalizarTexto(operadorRecepcao));
        registro.setObservacao(normalizarTexto(observacao));
        registro.setDataHora(Instant.now());
        historicos.save(registro);

        return salva;
    }

    @Transactional(readOnly = true)
    public List<HistoricoChaveResponse> listarHistorico(Long unidadeId, Long chaveId) {
        List<HistoricoChave> registros;
        if (unidadeId != null && chaveId != null) {
            registros = historicos.findByUnidadeIdAndChaveIdOrderByDataHoraDesc(unidadeId, chaveId);
        } else if (chaveId != null) {
            registros = historicos.findByChaveIdOrderByDataHoraDesc(chaveId);
        } else if (unidadeId != null) {
            registros = historicos.findByUnidadeIdOrderByDataHoraDesc(unidadeId);
        } else {
            registros = historicos.findAllByOrderByDataHoraDesc();
        }

        if (registros.isEmpty()) {
            return List.of();
        }

        Set<Long> chaveIds = registros.stream()
                .map(HistoricoChave::getChaveId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> codigosPorChave = new HashMap<>();
        chaves.findAllById(chaveIds).forEach(c -> codigosPorChave.put(c.getId(), c.getCodigo()));

        Set<Long> salaIds = registros.stream()
                .map(HistoricoChave::getSalaId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> nomesPorSala = new HashMap<>();
        if (!salaIds.isEmpty()) {
            salas.findAllById(salaIds).forEach((Sala s) -> nomesPorSala.put(s.getId(), s.getNome()));
        }

        Set<Long> instrutorIdsSemNome = registros.stream()
                .filter(h -> (h.getInstrutorNome() == null || h.getInstrutorNome().isBlank())
                        && h.getInstrutorId() != null)
                .map(HistoricoChave::getInstrutorId)
                .collect(Collectors.toSet());
        Map<Long, String> nomesPorInstrutor = new HashMap<>();
        if (!instrutorIdsSemNome.isEmpty()) {
            usuarios.findAllById(instrutorIdsSemNome)
                    .forEach((Usuario u) -> nomesPorInstrutor.put(u.getId(), u.getNome()));
        }

        return registros.stream().map(h -> {
            String codigo = codigosPorChave.get(h.getChaveId());
            if (codigo == null || codigo.isBlank()) {
                codigo = "#" + h.getChaveId();
            }
            String salaNome = h.getSalaId() == null ? null : nomesPorSala.get(h.getSalaId());
            String instrutorNome = h.getInstrutorNome();
            if ((instrutorNome == null || instrutorNome.isBlank()) && h.getInstrutorId() != null) {
                instrutorNome = nomesPorInstrutor.get(h.getInstrutorId());
            }
            return new HistoricoChaveResponse(
                    h.getId(),
                    h.getChaveId(),
                    codigo,
                    h.getSalaId(),
                    salaNome,
                    h.getUnidadeId(),
                    h.getAcao(),
                    h.getStatusAnterior(),
                    h.getStatusNovo(),
                    h.getInstrutorId(),
                    instrutorNome,
                    h.getOperadorRecepcao(),
                    h.getObservacao(),
                    h.getDataHora()
            );
        }).toList();
    }

    public void excluir(Long id) {
        chaves.delete(buscar(id));
    }

    private void validar(Chave chave) {
        var sala = salas.findById(chave.getSalaId()).orElseThrow(() -> new RecursoNaoEncontradoException("Sala", chave.getSalaId()));
        if (!sala.getUnidadeId().equals(chave.getUnidadeId()))
            throw new RegraDeNegocioException("A sala nao pertence a unidade informada");
    }

    private String normalizarTexto(String valor) {
        if (valor == null) {
            return null;
        }
        String limpo = valor.trim();
        return limpo.isEmpty() ? null : limpo;
    }
}
