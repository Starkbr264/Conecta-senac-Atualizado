package conecta.demo.service;

import conecta.demo.dto.ReservaRequest;
import conecta.demo.dto.RespostaSolicitacaoRequest;
import conecta.demo.dto.SolicitacaoRequest;
import conecta.demo.exception.RegraDeNegocioException;
import conecta.demo.exception.RecursoNaoEncontradoException;
import conecta.demo.exception.AcessoNegadoException;
import conecta.demo.model.*;
import conecta.demo.repository.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SolicitacaoService {
    private final SolicitacaoRepository solicitacoes;
    private final SalaRepository salas;
    private final UsuarioRepository usuarios;
    private final ReservaService reservas;
    private final NotificacaoRepository notificacoes;
    private final IdAllocatorService ids;
    private final TurmaRepository turmas;
    private final UnidadeRepository unidades;
    private final SolicitacaoTemporalService temporal;
    private final SolicitacaoExpiracaoService expiracao;
    private final UsuarioAtual usuarioAtual;

    public SolicitacaoService(SolicitacaoRepository solicitacoes, SalaRepository salas, UsuarioRepository usuarios, ReservaService reservas, NotificacaoRepository notificacoes) {
        this(solicitacoes, salas, usuarios, reservas, notificacoes, null, null, null,
                new SolicitacaoTemporalService(java.time.Clock.systemUTC(),
                        java.time.ZoneId.of("America/Sao_Paulo"), java.util.Map.of()), null,
                new UsuarioAtual(usuarios));
    }

    public SolicitacaoService(SolicitacaoRepository solicitacoes, SalaRepository salas, UsuarioRepository usuarios, ReservaService reservas, NotificacaoRepository notificacoes, IdAllocatorService ids, TurmaRepository turmas, UnidadeRepository unidades, SolicitacaoTemporalService temporal) {
        this(solicitacoes, salas, usuarios, reservas, notificacoes, ids, turmas, unidades, temporal, null,
                new UsuarioAtual(usuarios));
    }

    public SolicitacaoService(SolicitacaoRepository solicitacoes, SalaRepository salas, UsuarioRepository usuarios, ReservaService reservas, NotificacaoRepository notificacoes, IdAllocatorService ids, TurmaRepository turmas, UnidadeRepository unidades, SolicitacaoTemporalService temporal, SolicitacaoExpiracaoService expiracao) {
        this(solicitacoes, salas, usuarios, reservas, notificacoes, ids, turmas, unidades, temporal,
                expiracao, new UsuarioAtual(usuarios));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SolicitacaoService(SolicitacaoRepository solicitacoes, SalaRepository salas, UsuarioRepository usuarios, ReservaService reservas, NotificacaoRepository notificacoes, IdAllocatorService ids, TurmaRepository turmas, UnidadeRepository unidades, SolicitacaoTemporalService temporal, SolicitacaoExpiracaoService expiracao, UsuarioAtual usuarioAtual) {
        this.solicitacoes = solicitacoes;
        this.salas = salas;
        this.usuarios = usuarios;
        this.reservas = reservas;
        this.notificacoes = notificacoes;
        this.ids = ids;
        this.turmas = turmas;
        this.unidades = unidades;
        this.temporal = temporal;
        this.expiracao = expiracao;
        this.usuarioAtual = usuarioAtual;
    }

    /**
     * Snapshot dos dados temporais de uma solicitacao persistida.
     *
     * <p>O {@code /api/sinc} materializa o payload APLICANDO-O sobre a mesma
     * entidade JPA existente (mutacao no lugar), entao o estado anterior precisa
     * ser capturado antes dos setters para distinguir uma alteracao efetiva de
     * um reenvio de delta sem mudanca relevante.
     */
    public record EstadoTemporalSolicitacao(LocalDate data, LocalDate dataInicio, LocalDate dataFim,
            List<String> datasEspecificas, Set<String> turnos, String horaInicio, String horaFim) {

        static EstadoTemporalSolicitacao de(Solicitacao s) {
            return new EstadoTemporalSolicitacao(s.getData(), s.getDataInicio(), s.getDataFim(),
                    s.getDatasEspecificas(), s.getTurnos(), s.getHoraInicio(), s.getHoraFim());
        }

        /** True quando o payload mexeu em algum dado temporal da solicitacao. */
        boolean alteradoEmRelacao(Solicitacao atual) {
            return !Objects.equals(data, atual.getData())
                    || !Objects.equals(dataInicio, atual.getDataInicio())
                    || !Objects.equals(dataFim, atual.getDataFim())
                    || !Objects.equals(datasEspecificas, atual.getDatasEspecificas())
                    || !Objects.equals(turnos, atual.getTurnos())
                    || !Objects.equals(horaInicio, atual.getHoraInicio())
                    || !Objects.equals(horaFim, atual.getHoraFim());
        }
    }

    /**
     * Valida uma solicitacao recebida do /api/sinc sem persisti-la.
     *
     * <p>Confere que sala, instrutor, unidade (e turma, quando informada)
     * existem e pertencem a mesma unidade da solicitacao — nenhum registro
     * orfao nem referencia cruzada entre unidades entra no banco.
     *
     * <p>Em seguida aplica a MESMA regra temporal da criacao normal
     * ({@link SolicitacaoTemporalService}, fuso America/Sao_Paulo e horario do
     * servidor): sempre em criacao, e em atualizacao apenas quando o payload
     * altera efetivamente os dados temporais. Solicitacoes historicas cujos
     * dados nao mudaram seguem preservadas.
     *
     * @param anterior estado persistido antes da aplicacao do payload;
     *                {@code null} quando a solicitacao esta sendo criada
     */
    void validarParaSincronizacao(Solicitacao sol, EstadoTemporalSolicitacao anterior) {
        if (sol.getSalaId() == null || sol.getInstrutorId() == null || sol.getUnidadeId() == null || sol.getData() == null)
            throw new RegraDeNegocioException("Sala, instrutor, unidade e data da solicitacao sao obrigatorios");
        if (sol.getUnidadeId() == null || !unidades.existsById(sol.getUnidadeId()))
            throw new RegraDeNegocioException("Unidade da solicitacao nao existe");
        Sala sala = salas.findById(sol.getSalaId())
                .orElseThrow(() -> new RegraDeNegocioException("Sala da solicitacao nao existe"));
        Usuario instrutor = usuarios.findById(sol.getInstrutorId())
                .orElseThrow(() -> new RegraDeNegocioException("Instrutor da solicitacao nao existe"));
        if (!sol.getUnidadeId().equals(sala.getUnidadeId())
                || !sol.getUnidadeId().equals(instrutor.getUnidadeId()))
            throw new RegraDeNegocioException("Solicitacao deve usar instrutor, sala e unidade compativeis");
        if (sol.getTurmaId() != null) {
            Turma turma = turmas.findById(sol.getTurmaId())
                    .orElseThrow(() -> new RegraDeNegocioException("Turma da solicitacao nao existe"));
            if (!sol.getUnidadeId().equals(turma.getUnidadeId()))
                throw new RegraDeNegocioException("Turma da solicitacao nao pertence a mesma unidade");
            validarTurnosDaTurma(turma, sol.getTurnos());
        }
        // Regra temporal unica (mesmo servico da criacao normal). Revalida em
        // criacao e sempre que o payload alterar dados temporais; registros
        // historicos com dados temporais inalterados nao sao rejeitados aqui.
        if (anterior == null || anterior.alteradoEmRelacao(sol)) {
            temporal.validar(dataInicio(sol), dataFim(sol), sol.getDatasEspecificas(),
                    sol.getTurnos() == null ? List.of() : sol.getTurnos(),
                    sol.getHoraInicio(), sol.getHoraFim());
        }
    }

    /**
     * Autoriza a autoria de uma solicitacao recebida pelo /api/sinc antes de
     * qualquer mutacao da entidade persistida.
     *
     * <p>Para criacao, {@code persistida} e nula e a autoria e conferida
     * somente contra o payload. Para atualizacao ou remocao, a autoria do
     * registro persistido tambem precisa ser a do instrutor autenticado.
     * Coordenadores e administradores mantem o escopo de unidade/global
     * validado pelo {@code SincService}.
     */
    void validarAutoriaParaSincronizacao(Solicitacao persistida, Long instrutorId, Long unidadeId) {
        Usuario atual = usuarioAtual.obrigatorio();
        if (atual.getPerfil() != Perfil.INSTRUTOR) return;
        if (persistida != null && !Objects.equals(atual.getId(), persistida.getInstrutorId())) {
            throw new AcessoNegadoException("Instrutor so pode alterar solicitacao propria");
        }
        exigirAutoriaDoInstrutor(atual, instrutorId, unidadeId);
    }

    /**
     * Impede que o sync seja usado como atalho para a decisao administrativa
     * de uma solicitacao. Campos ausentes representam um delta sem alteracao;
     * campos presentes precisam manter exatamente o valor persistido.
     */
    void validarCamposDecisoriosParaSincronizacao(
            Solicitacao persistida, Map<String, Object> payload, boolean criacao) {
        Usuario atual = usuarioAtual.obrigatorio();
        if (atual.getPerfil() != Perfil.INSTRUTOR) return;

        if (criacao) {
            if (statusDoPayload(payload).isPresent()
                    && statusDoPayload(payload).get() != StatusSolicitacao.PENDENTE) {
                rejeitarDecisaoViaSync();
            }
            rejeitarValorInicial(payload, "resposta");
            rejeitarValorInicial(payload, "respondidaEm");
            rejeitarValorInicial(payload, "origemStatus");
            rejeitarValorInicial(payload, "motivoStatus");
            return;
        }

        if (persistida == null) return;
        if (payload.containsKey("status")
                && statusDoPayload(payload).orElse(StatusSolicitacao.PENDENTE) != persistida.getStatus()) {
            rejeitarDecisaoViaSync();
        }
        verificarTextoDecisorio(payload, "resposta", persistida.getResposta());
        verificarTextoDecisorio(payload, "origemStatus", persistida.getOrigemStatus());
        verificarTextoDecisorio(payload, "motivoStatus", persistida.getMotivoStatus());
        if (payload.containsKey("respondidaEm")) {
            Instant recebido = instantDoPayload(payload.get("respondidaEm"));
            if (!Objects.equals(recebido, persistida.getRespondidaEm())) {
                rejeitarDecisaoViaSync();
            }
        }
    }

    private java.util.Optional<StatusSolicitacao> statusDoPayload(Map<String, Object> payload) {
        Object valor = payload.get("status");
        if (valor == null || valor.toString().isBlank()) {
            return java.util.Optional.of(StatusSolicitacao.PENDENTE);
        }
        try {
            return java.util.Optional.of(StatusSolicitacao.from(valor.toString()));
        } catch (IllegalArgumentException ex) {
            throw new AcessoNegadoException("Instrutor nao pode alterar campos decisorios via sync");
        }
    }

    private void rejeitarValorInicial(Map<String, Object> payload, String campo) {
        if (payload.containsKey(campo) && payload.get(campo) != null) {
            rejeitarDecisaoViaSync();
        }
    }

    private void verificarTextoDecisorio(Map<String, Object> payload, String campo, String persistido) {
        if (payload.containsKey(campo)) {
            String recebido = payload.get(campo) == null ? null : payload.get(campo).toString();
            if (!Objects.equals(recebido, persistido)) rejeitarDecisaoViaSync();
        }
    }

    private Instant instantDoPayload(Object valor) {
        if (valor == null || valor.toString().isBlank()) return null;
        try {
            return Instant.parse(valor.toString());
        } catch (RuntimeException ex) {
            throw new AcessoNegadoException("Instrutor nao pode alterar campos decisorios via sync");
        }
    }

    private void rejeitarDecisaoViaSync() {
        throw new AcessoNegadoException("Instrutor nao pode alterar campos decisorios via sync");
    }

    public List<Solicitacao> listar(Long unidadeId, Long instrutorId) {
        Usuario atual = exigirUsuarioLeitura();
        if (atual.getPerfil() == Perfil.ADMIN) {
            if (expiracao != null) expiracao.expirarVencidas();
            if (instrutorId != null) return solicitacoes.findByInstrutorId(instrutorId);
            return unidadeId == null ? solicitacoes.findAll() : solicitacoes.findByUnidadeId(unidadeId);
        }

        Long unidadePropria = atual.getUnidadeId();
        if (unidadeId != null && !unidadeId.equals(unidadePropria))
            throw new AcessoNegadoException("Acesso negado a outra unidade");

        List<Solicitacao> resultado;
        if (atual.getPerfil() == Perfil.INSTRUTOR) {
            if (instrutorId != null && !instrutorId.equals(atual.getId()))
                throw new AcessoNegadoException("Instrutor so pode listar as proprias solicitacoes");
            resultado = solicitacoes.findByUnidadeIdAndInstrutorId(unidadePropria, atual.getId());
        } else if (instrutorId != null) {
            resultado = solicitacoes.findByUnidadeIdAndInstrutorId(unidadePropria, instrutorId);
        } else {
            resultado = solicitacoes.findByUnidadeId(unidadePropria);
        }
        expirarEscopadas(resultado);
        return resultado;
    }

    public Solicitacao buscar(Long id) {
        Usuario atual = exigirUsuarioLeitura();
        Solicitacao solicitacao = solicitacoes.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Solicitacao", id));
        exigirLeituraSolicitacao(atual, solicitacao);
        if (expiracao != null) expiracao.expirarSeVencida(solicitacao);
        return solicitacao;
    }

    private Usuario exigirUsuarioLeitura() {
        Usuario atual = usuarioAtual.obrigatorio();
        if (atual.getPerfil() == null)
            throw new AcessoNegadoException("Perfil nao autorizado para leitura");
        if (atual.getPerfil() != Perfil.ADMIN && atual.getUnidadeId() == null)
            throw new AcessoNegadoException("Usuario autenticado nao possui unidade");
        return atual;
    }

    private void exigirLeituraSolicitacao(Usuario atual, Solicitacao solicitacao) {
        if (atual.getPerfil() == Perfil.ADMIN) return;
        if (!Objects.equals(atual.getUnidadeId(), solicitacao.getUnidadeId()))
            throw new AcessoNegadoException("Acesso negado a outra unidade");
        if (atual.getPerfil() == Perfil.INSTRUTOR
                && !Objects.equals(atual.getId(), solicitacao.getInstrutorId()))
            throw new AcessoNegadoException("Instrutor so pode consultar as proprias solicitacoes");
    }

    private void expirarEscopadas(List<Solicitacao> resultado) {
        if (expiracao == null || resultado == null) return;
        resultado.forEach(expiracao::expirarSeVencida);
    }

    public Map<String, Object> configuracaoTemporal() {
        return temporal.configuracao();
    }

    /** Recupera pendências vencidas antes de qualquer lote do cliente. */
    public int expirarVencidas() {
        return expiracao == null ? 0 : expiracao.expirarVencidas();
    }

    public Solicitacao criar(SolicitacaoRequest r) {
        Sala sala = salas.findById(r.salaId()).orElseThrow(() -> new RecursoNaoEncontradoException("Sala", r.salaId()));
        Usuario instrutor = usuarios.findById(r.instrutorId()).orElseThrow(() -> new RecursoNaoEncontradoException("Instrutor", r.instrutorId()));
        if (!instrutor.getUnidadeId().equals(r.unidadeId()) || !sala.getUnidadeId().equals(r.unidadeId()))
            throw new RegraDeNegocioException("Solicitacao deve usar instrutor, sala e unidade compativeis");
        Usuario ator = validarAutoriaAntesDaPersistencia(r);
        if (r.turnos() == null || r.turnos().isEmpty())
            throw new RegraDeNegocioException("A solicitacao deve ter ao menos um turno");
        validarTurma(r.turmaId(), r.unidadeId(), r.turnos());
        temporal.validar(dataInicio(r), dataFim(r), r.datasEspecificas(),
                r.turnos(), r.horaInicio(), r.horaFim());
        if (duplicada(r)) {
            throw new RegraDeNegocioException("Ja existe uma solicitacao pendente equivalente");
        }
        for (String turno : r.turnos()) {
            reservas.validarParaSolicitacao(new ReservaRequest(
                    r.salaId(), r.turmaId(), turno, r.diasSemana(),
                    r.dataInicio() != null ? r.dataInicio() : r.data(),
                    r.dataFim() != null ? r.dataFim() : r.data(),
                    r.horaInicio(), r.horaFim(), r.instrutorId(), r.unidadeId()));
        }

        Solicitacao s = new Solicitacao();
        s.setSalaId(r.salaId());
        s.setInstrutorId(r.instrutorId());
        s.setTurmaId(r.turmaId());
        s.setTurnos(r.turnos() == null ? new LinkedHashSet<>() : r.turnos());
        s.setData(r.data());
        s.setDataInicio(r.dataInicio());
        s.setDataFim(r.dataFim());
        s.setDiasSemana(r.diasSemana() == null ? new LinkedHashSet<>() : r.diasSemana());
        s.setDatasEspecificas(r.datasEspecificas() == null ? List.of() : r.datasEspecificas());
        s.setHoraInicio(r.horaInicio());
        s.setHoraFim(r.horaFim());
        s.setModo(r.modo());
        s.setTurno(r.turno());
        s.setMotivo(r.motivo());
        s.setUnidadeId(r.unidadeId());
        s.setId(proximoId());
        Solicitacao salva = solicitacoes.save(s);
        if (ator.getPerfil() == Perfil.INSTRUTOR) {
            notificarNovaSolicitacao(salva, instrutor, sala);
        }
        return salva;
    }

    /**
     * Emite a coletiva de nova solicitacao somente para criacao por
     * INSTRUTOR autenticado em seu proprio nome e unidade. Usada pela criacao
     * REST direta e pela criacao via /api/sinc; atualizacoes nao passam por aqui.
     */
    public void notificarNovaSolicitacao(Solicitacao salva) {
        if (salva == null || notificacoes == null) return;
        Usuario atual = usuarioAtual.obrigatorio();
        if (atual.getPerfil() != Perfil.INSTRUTOR) return;
        exigirAutoriaDoInstrutor(atual, salva.getInstrutorId(), salva.getUnidadeId());
        Usuario instrutor = usuarios.findById(salva.getInstrutorId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Instrutor", salva.getInstrutorId()));
        Sala sala = salas.findById(salva.getSalaId()).orElse(null);
        notificarNovaSolicitacao(salva, instrutor, sala);
    }

    private void notificarNovaSolicitacao(Solicitacao salva, Usuario instrutor, Sala sala) {
        if (salva == null || instrutor == null || notificacoes == null) return;

        String nomeSala = sala == null || sala.getNome() == null || sala.getNome().isBlank()
                ? "?" : sala.getNome();
        String nomeInstrutor = instrutor.getNome() == null || instrutor.getNome().isBlank()
                ? "" : instrutor.getNome();
        LocalDate inicio = dataInicio(salva);
        LocalDate fim = dataFim(salva);
        boolean periodo = !Objects.equals(inicio, fim);
        boolean especificas = salva.getDatasEspecificas() != null && salva.getDatasEspecificas().size() > 1;
        StringBuilder msg = new StringBuilder();
        msg.append(nomeInstrutor).append(" solicitou a sala \"").append(nomeSala).append("\" em ");
        msg.append(labelData(inicio));
        if (especificas) {
            msg.append(" (").append(salva.getDatasEspecificas().size()).append(" data(s))");
        } else if (periodo) {
            msg.append(" até ").append(labelData(fim));
        }
        if (salva.getHoraInicio() != null && !salva.getHoraInicio().isBlank()
                && salva.getHoraFim() != null && !salva.getHoraFim().isBlank()) {
            msg.append(" das ").append(salva.getHoraInicio()).append(" às ").append(salva.getHoraFim());
        }
        msg.append(".");

        Notificacao n = new Notificacao();
        n.setId(proximoIdNotificacao());
        n.setTipo("solic");
        n.setTitulo("Nova Solicitação de Sala");
        n.setMsg(msg.toString());
        n.setParaPerfil(Perfil.COORDENADOR.json());
        n.setParaId(null);
        n.setUnidadeId(salva.getUnidadeId());
        n.setLida(false);
        n.setCriadaEm(Instant.now());
        notificacoes.save(n);
    }

    private Usuario validarAutoriaAntesDaPersistencia(SolicitacaoRequest r) {
        Usuario atual = usuarioAtual.obrigatorio();
        exigirAutoriaDoInstrutor(atual, r.instrutorId(), r.unidadeId());
        return atual;
    }

    private void exigirAutoriaDoInstrutor(Usuario atual, Long instrutorId, Long unidadeId) {
        if (atual.getPerfil() != Perfil.INSTRUTOR) return;
        if (!Objects.equals(atual.getId(), instrutorId)
                || !Objects.equals(atual.getUnidadeId(), unidadeId)
                || unidadeId == null) {
            throw new AcessoNegadoException("Instrutor so pode criar solicitacao em seu nome e unidade");
        }
    }

    private String labelData(LocalDate data) {
        if (data == null) return "?";
        return data.getDayOfMonth() + "/" + data.getMonthValue() + "/" + data.getYear();
    }

    private Long proximoId() {
        if (ids != null) return ids.next("solicitacoes", () -> solicitacoes.findAll().stream().mapToLong(Solicitacao::getId).max().orElse(0L));
        return solicitacoes.findAll().stream().mapToLong(Solicitacao::getId).max().orElse(0L) + 1;
    }

    private Long proximoIdNotificacao() {
        if (ids != null) return ids.next("notificacoes", () -> notificacoes.findAll().stream().mapToLong(Notificacao::getId).max().orElse(0L));
        return notificacoes.findAll().stream().mapToLong(Notificacao::getId).max().orElse(0L) + 1;
    }

    public Solicitacao responder(Long id, RespostaSolicitacaoRequest resposta) {
        Solicitacao s = solicitacoes.findByIdForUpdate(id)
                .orElseGet(() -> solicitacoes.findById(id)
                        .orElseThrow(() -> new RecursoNaoEncontradoException("Solicitacao", id)));
        if (expiracao != null) expiracao.expirarSeVencida(s);
        validarUnidadeDoUsuario(s);
        if (s.getStatus() != StatusSolicitacao.PENDENTE)
            throw new RegraDeNegocioException("Esta solicitacao ja foi respondida");

        boolean aprovar = "aprovar".equalsIgnoreCase(resposta.decisao());
        if (!aprovar && !"recusar".equalsIgnoreCase(resposta.decisao()))
            throw new RegraDeNegocioException("Decisao deve ser aprovar ou recusar");

        if (aprovar) {
            if (s.getTurnos().isEmpty())
                throw new RegraDeNegocioException("A solicitacao deve ter ao menos um turno");
            validarTurma(s.getTurmaId(), s.getUnidadeId(), s.getTurnos());
            if (solicitacaoPendenteEquivalente(s)) {
                throw new RegraDeNegocioException("Ja existe uma solicitacao pendente equivalente");
            }
            temporal.validar(dataInicio(s), dataFim(s), s.getDatasEspecificas(),
                    s.getTurnos(), s.getHoraInicio(), s.getHoraFim());
            for (String turno : s.getTurnos()) {
                reservas.criar(new ReservaRequest(s.getSalaId(), s.getTurmaId(), turno, s.getDiasSemana(), s.getDataInicio() != null ? s.getDataInicio() : s.getData(), s.getDataFim() != null ? s.getDataFim() : s.getData(), s.getHoraInicio(), s.getHoraFim(), s.getInstrutorId(), s.getUnidadeId()));
            }
            s.setStatus(StatusSolicitacao.APROVADA);
        } else {
            s.setStatus(StatusSolicitacao.RECUSADA);
        }

        s.setResposta(resposta.resposta());
        s.setRespondidaEm(Instant.now());
        Solicitacao salva = solicitacoes.save(s);

        Notificacao n = new Notificacao();
        n.setId(proximoIdNotificacao());
        n.setTipo(aprovar ? "aprovada" : "recusada");
        n.setTitulo(aprovar ? "Solicitacao aprovada" : "Solicitacao recusada");
        n.setMsg(resposta.resposta() == null ? "Sua solicitacao foi respondida." : resposta.resposta());
        n.setParaPerfil("instrutor");
        n.setParaId(s.getInstrutorId());
        n.setUnidadeId(s.getUnidadeId());
        notificacoes.save(n);
        return salva;
    }

    public Solicitacao cancelar(Long id, String motivo) {
        Solicitacao s = solicitacoes.findByIdForUpdate(id)
                .orElseGet(() -> solicitacoes.findById(id)
                        .orElseThrow(() -> new RecursoNaoEncontradoException("Solicitacao", id)));
        if (expiracao != null) expiracao.expirarSeVencida(s);
        validarUnidadeDoUsuario(s);
        if (s.getStatus() != StatusSolicitacao.PENDENTE)
            throw new RegraDeNegocioException("Somente solicitacoes pendentes podem ser canceladas");

        String justificativa = motivo == null || motivo.isBlank()
                ? "Solicitação cancelada pelo coordenador"
                : motivo.trim();
        s.setStatus(StatusSolicitacao.CANCELADA);
        s.setOrigemStatus("COORDENADOR");
        s.setMotivoStatus(justificativa);
        s.setResposta(justificativa);
        s.setRespondidaEm(Instant.now());
        Solicitacao salva = solicitacoes.save(s);

        Notificacao n = new Notificacao();
        n.setId(proximoIdNotificacao());
        n.setTipo("cancelada");
        n.setTitulo("Solicitacao cancelada");
        n.setMsg(justificativa);
        n.setParaPerfil("instrutor");
        n.setParaId(s.getInstrutorId());
        n.setUnidadeId(s.getUnidadeId());
        notificacoes.save(n);
        return salva;
    }

    private void validarUnidadeDoUsuario(Solicitacao solicitacao) {
        Usuario atual = usuarioAtual.obrigatorio();
        if (atual.getPerfil() == null)
            throw new AcessoNegadoException("Perfil nao autorizado para alterar solicitacao");
        if (atual.getPerfil() == Perfil.ADMIN) return;
        Long unidadeUsuario = atual.getUnidadeId();
        if (unidadeUsuario == null)
            throw new AcessoNegadoException("Usuario autenticado nao possui unidade");
        if (!Objects.equals(unidadeUsuario, solicitacao.getUnidadeId()))
            throw new AcessoNegadoException("Usuario nao pode alterar solicitacao de outra unidade");
    }

    private LocalDate dataInicio(SolicitacaoRequest r) {
        return r.dataInicio() != null ? r.dataInicio() : r.data();
    }

    private LocalDate dataFim(SolicitacaoRequest r) {
        return r.dataFim() != null ? r.dataFim() : r.data();
    }

    private LocalDate dataInicio(Solicitacao s) {
        return s.getDataInicio() != null ? s.getDataInicio() : s.getData();
    }

    private LocalDate dataFim(Solicitacao s) {
        return s.getDataFim() != null ? s.getDataFim() : s.getData();
    }

    /**
     * A turma atualmente possui um turno cadastrado por registro. A regra fica
     * centralizada aqui para ser aplicada na criacao/sincronizacao e na
     * aprovacao, sem confiar no turno enviado pelo frontend.
     */
    private void validarTurma(Long turmaId, Long unidadeId, Set<String> turnos) {
        if (turmaId == null) return;
        Turma turma = turmas.findById(turmaId)
                .orElseThrow(() -> new RegraDeNegocioException("Turma da solicitacao nao existe"));
        if (!Objects.equals(unidadeId, turma.getUnidadeId()))
            throw new RegraDeNegocioException("Turma da solicitacao nao pertence a unidade");
        validarTurnosDaTurma(turma, turnos);
    }

    private void validarTurnosDaTurma(Turma turma, Set<String> turnos) {
        if (turnos == null || turnos.isEmpty())
            throw new RegraDeNegocioException("A solicitacao deve ter ao menos um turno");
        String turnoTurma = turma.getTurno();
        boolean incompatibilidade = turnoTurma == null || turnos.stream()
                .anyMatch(turno -> turno == null || !turnoTurma.equalsIgnoreCase(turno));
        if (incompatibilidade)
            throw new RegraDeNegocioException(
                    "A solicitacao deve usar o turno da turma: " + turnoTurma);
    }

    private boolean duplicada(SolicitacaoRequest r) {
        return solicitacoes.findByUnidadeId(r.unidadeId()).stream()
                .filter(s -> s.getStatus() == StatusSolicitacao.PENDENTE)
                .anyMatch(s -> Objects.equals(s.getInstrutorId(), r.instrutorId())
                        && Objects.equals(s.getSalaId(), r.salaId())
                        && Objects.equals(s.getTurmaId(), r.turmaId())
                        && Objects.equals(dataInicio(s), dataInicio(r))
                        && Objects.equals(dataFim(s), dataFim(r))
                        && Objects.equals(s.getHoraInicio(), r.horaInicio())
                        && Objects.equals(s.getHoraFim(), r.horaFim())
                        && Objects.equals(s.getTurnos(), r.turnos())
                        && Objects.equals(s.getDiasSemana(), r.diasSemana()));
    }

    private boolean solicitacaoPendenteEquivalente(Solicitacao atual) {
        return solicitacoes.findByUnidadeId(atual.getUnidadeId()).stream()
                .filter(s -> s.getId() != null && !s.getId().equals(atual.getId()))
                .filter(s -> s.getStatus() == StatusSolicitacao.PENDENTE)
                .anyMatch(s -> Objects.equals(s.getInstrutorId(), atual.getInstrutorId())
                        && Objects.equals(s.getSalaId(), atual.getSalaId())
                        && Objects.equals(s.getTurmaId(), atual.getTurmaId())
                        && Objects.equals(dataInicio(s), dataInicio(atual))
                        && Objects.equals(dataFim(s), dataFim(atual))
                        && Objects.equals(s.getTurnos(), atual.getTurnos())
                        && Objects.equals(s.getDiasSemana(), atual.getDiasSemana()));
    }
}
