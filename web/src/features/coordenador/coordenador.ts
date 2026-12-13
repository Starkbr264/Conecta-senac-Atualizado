/**
 * Painel do Coordenador (`coordenador.html`).
 *
 * Migrado de `_js_original/coordenador_page.js`.
 *
 * Secoes:
 *   Dashboard    — resumo da unidade (salas, turmas ativas, reservas, solicitacoes)
 *   Salas        — CRUD de salas da unidade
 *   Turmas       — CRUD de turmas com instrutor vinculado
 *   Reservas     — CRUD de reservas recorrentes e pontuais
 *   Instrutores  — listagem e atribuicao de turmas a instrutores
 *   Mapa         — ocupacao em tempo real + override manual de status
 *   Solicitacoes — aprovacao/recusa dos pedidos dos instrutores
 *   Notificacoes — avisos do sistema
 *   Calendario   — calendario mensal/semanal das reservas da unidade
 *
 * Aprovacao de solicitacoes cria as reservas automaticamente.
 *
 * Codigo morto removido na conversao (documentado no relatorio):
 *  - `abrirAtrib`/`salvarAtrib`/`rdSalas`/`rdTurmas`/`rdReservas`/`rdInstrutores`
 *    originais, todas reescritas depois por monkey-patch; as versoes originais
 *    ficavam inalcancaveis.
 *  - `rdMapaDebounced` + `_mapaTimer`: nunca chamados por nenhum handler.
 *  - `labelStatus` local: duplicava `core/format`.
 */

import {
  addNotifAsync,
  addReservaAsync,
  addSalaAsync,
  addTurmaAsync,
  countNaoLidas,
  delReservaAsync,
  delSalaAsync,
  delTurmaAsync,
  getNotifsPara,
  getReservaById,
  getReservas,
  getSalaById,
  getSalas,
  getSalasByUnidade,
  getSolics,
  getTurmaById,
  getTurmas,
  getUserById,
  getUsersByPerfil,
  initDados,
  isSyncPendenteOwnedBy,
  marcarTodasLidas,
  setOverrideAsync,
  SincronizacaoPendenteError,
  ehRejeicaoDefinitiva,
  updReservaAsync,
  updSalaAsync,
  updSolicAsync,
  updTurmaAsync,
  responderSolicAsync,
  cancelarSolicAsync,
  cacheDashboardConfiavel,
  CACHE,
  invalidatePendingDataRead,
  salvarPrivado,
  unidadePadrao,
  type NovoSala,
  type OverrideSala,
  type SyncPendente,
} from '../../core/storage';
import {
  calcStatus,
  esc,
  fmtData,
  fmtDateTime,
  hojeISO,
  htmlStatus,
  labelSalaStatus,
  labelStatus,
} from '../../core/format';
import { fmsg, fmsgHide, modalAbrir, modalFechar, toast } from '../../core/ui';
import { getSessao } from '../../core/theme';
import { initLogo, initSidebar, requirePerfil } from '../../core/auth';
import { ErroApi, buscarStatusSalas, buscarDados, type SalaStatusRemoto } from '../../core/api';
import { carregarConfiguracaoTemporal, classificarTurno, hojeTemporalISO } from '../../core/temporal';
import {
  filtrarLista,
  lerFiltros,
  montarBarraPesquisaFiltros,
  type ConfigBarraFiltros,
} from '../../core/filters';
import { byId, tryById } from '../../core/dom';
import { createDataSyncController } from '../../core/data-sync';
import { ultimaSincronizacaoFalhou } from '../../core/storage';
import { rdCalendario } from '../calendario/calendario';
import { verificarConflito, type ReservaCandidata } from '../dashboard/reservas';
import { renderMapaChips, type MapaStatus } from '../mapa/mapa-ui';
import { calcularStatusSala, mesclarStatusRemoto, STATUS_UI } from '../mapa/sala-status';
import { turnosCompativeisComTurma } from '../instrutor/turnos';
import type {
  DiaSemana,
  Sessao,
  Solicitacao,
  Reserva,
  Sala,
  StatusManualSala,
  StatusSala,
  StatusSolicitacao,
  Turma,
  Turno,
} from '../../types';

const DIAS: Array<{ v: DiaSemana; l: string }> = [
  { v: 'seg', l: 'SEG' },
  { v: 'ter', l: 'TER' },
  { v: 'qua', l: 'QUA' },
  { v: 'qui', l: 'QUI' },
  { v: 'sex', l: 'SEX' },
  { v: 'sab', l: 'SÁB' },
];

const TURNOS: Turno[] = ['Matutino', 'Vespertino', 'Noturno'];

let sess: Sessao | null = null;
let editSalaId: number | null = null;
let editTurmaId: number | null = null;
let editReservaId: number | null = null;

const MOTIVO_MAX = 120;
const STATUS_COM_MOTIVO: StatusManualSala[] = ['ocupada', 'iminente', 'manutencao', 'indisponivel'];

interface ModalMotivoSalaState {
  salaId: number;
  unidadeId: number;
  status: StatusManualSala;
  acionador: HTMLElement | null;
  salvando: boolean;
  pendente: boolean;
}

let modalMotivoSalaState: ModalMotivoSalaState | null = null;
let recusaSolicId: number | null = null;
let recusaSalvando = false;
let recusaErro: string | null = null;
export type DashboardEstado = 'carregando' | 'pronto' | 'offline' | 'erro';
export interface DashboardIndicadores {
  salas: number;
  turmasAtivas: number;
  reservas: number;
  solicitacoesPendentes: number;
}

export interface DashboardViewModel {
  salas: string;
  turmasAtivas: string;
  reservas: string;
  solicitacoesPendentes: string;
  mensagem: string | null;
}

function unidadeIdDashboardValido(valor: number | string | null | undefined): boolean {
  if (typeof valor === 'number') return Number.isSafeInteger(valor) && valor > 0;
  if (typeof valor !== 'string' || !/^\d+$/.test(valor.trim())) return false;
  const normalizado = Number(valor);
  return Number.isSafeInteger(normalizado) && normalizado > 0;
}

function mesmaUnidadeDashboard(
  registro: number | string | null | undefined,
  atual: number | string | null | undefined,
): boolean {
  if (!unidadeIdDashboardValido(registro) || !unidadeIdDashboardValido(atual)) return false;
  return Number(registro) === Number(atual);
}

/**
 * Mantém o estado visual do dashboard separado dos dados numéricos.
 * Assim, zero só é exibido quando o cálculo terminou de fato.
 */
export function dashboardViewModel(
  estado: DashboardEstado,
  indicadores: DashboardIndicadores = { salas: 0, turmasAtivas: 0, reservas: 0, solicitacoesPendentes: 0 },
): DashboardViewModel {
  if (estado === 'carregando') {
    return {
      salas: 'Carregando...',
      turmasAtivas: 'Carregando...',
      reservas: 'Carregando...',
      solicitacoesPendentes: 'Carregando...',
      mensagem: 'Carregando indicadores...',
    };
  }
  if (estado === 'erro') {
    return {
      salas: 'Indisponível',
      turmasAtivas: 'Indisponível',
      reservas: 'Indisponível',
      solicitacoesPendentes: 'Indisponível',
      mensagem: 'Não foi possível carregar os indicadores.',
    };
  }
  if (estado === 'offline') {
    return {
      salas: String(indicadores.salas),
      turmasAtivas: String(indicadores.turmasAtivas),
      reservas: String(indicadores.reservas),
      solicitacoesPendentes: String(indicadores.solicitacoesPendentes),
      mensagem: 'Sem conexão com o servidor. Exibindo dados salvos localmente.',
    };
  }
  return {
    salas: String(indicadores.salas),
    turmasAtivas: String(indicadores.turmasAtivas),
    reservas: String(indicadores.reservas),
    solicitacoesPendentes: String(indicadores.solicitacoesPendentes),
    mensagem: null,
  };
}

export function calcularIndicadoresDashboard(
  unidadeId: number | string | null | undefined,
  salas: Sala[],
  turmas: Turma[],
  reservas: Reserva[],
  solicitacoes: Solicitacao[],
): DashboardIndicadores {
  const turmasDaUnidade = turmas.filter((t) => mesmaUnidadeDashboard(t.unidadeId, unidadeId));
  return {
    salas: salas.filter((s) => mesmaUnidadeDashboard(s.unidadeId, unidadeId)).length,
    turmasAtivas: turmasDaUnidade.filter((t) => calcStatus(t) === 'ativa').length,
    reservas: reservas.filter((r) => mesmaUnidadeDashboard(r.unidadeId, unidadeId)).length,
    solicitacoesPendentes: solicitacoes.filter(
      (s) => mesmaUnidadeDashboard(s.unidadeId, unidadeId) && s.status === 'pendente',
    ).length,
  };
}

let dashboardEstado: DashboardEstado = 'carregando';
// Estado de carregamento inicial da área de solicitações: true até a primeira
// sincronização concluída (com sucesso ou falha). Evita exibir "Nenhuma
// solicitação recebida" enquanto os dados ainda estão sendo carregados.
let solicitacoesCarregando = true;
let autoSync: ReturnType<typeof createDataSyncController> | null = null;

export function estadoDashboardAposSincronizacao(
  falhou: boolean,
  possuiCacheConfiavel: boolean,
): DashboardEstado {
  if (!falhou) return 'pronto';
  return possuiCacheConfiavel ? 'offline' : 'erro';
}

function atualizarEstadoAposLeitura(falhou: boolean): void {
  dashboardEstado = estadoDashboardAposSincronizacao(
    falhou || ultimaSincronizacaoFalhou(),
    cacheDashboardConfiavel(),
  );
}

/** Inicializa o painel. Deve ser chamado uma vez pelo entry da pagina. */
export async function initCoordenador(): Promise<void> {
  autoSync?.stop();
  dashboardEstado = 'carregando';
  renderDashboardEstado();
  solicitacoesCarregando = true;
  try {
    await initDados();
    atualizarEstadoAposLeitura(false);
  } catch (err) {
    console.error('Falha ao carregar dados iniciais:', err);
    atualizarEstadoAposLeitura(true);
  }
  try {
    await carregarConfiguracaoTemporal();
  } catch (err) {
    console.warn('Configuração temporal indisponível:', err);
  }
  requirePerfil('coordenador');
  sess = getSessao();
  initModalMotivoSala();
  initSidebar();
  initLogo();
  ir('dashboard');
  atualizarBadges();
  solicitacoesCarregando = false;
  autoSync = createDataSyncController({
    sync: async () => {
      try {
        await initDados();
        atualizarEstadoAposLeitura(false);
      } catch (err) {
        atualizarEstadoAposLeitura(true);
        console.error('Falha ao atualizar dados do dashboard:', err);
      } finally {
        solicitacoesCarregando = false;
        rdSolics();
      }
    },
    onInvalidated: invalidatePendingDataRead,
    onUpdated: () => {
      solicitacoesCarregando = false;
      rdDash();
      rdSolics();
      atualizarBadges();
    },
    isVisible: () => typeof document === 'undefined' || document.visibilityState === 'visible',
  });
  autoSync.start();
}

function uid(): number | null {
  // Fallback para getSessao() caso initCoordenador tenha abortado antes de
  // definir `sess` (ex.: erro em carregarConfiguracaoTemporal). Evita que
  // rdSolics filtre todas as solicitações por unidadeId === null.
  return sess?.unidadeId ?? getSessao()?.unidadeId ?? null;
}

function refreshMapaCoord(): void {
  if (tryById('mapaSalas') !== null) rdMapa();
}

// ---------------------------------------------------------------------------
// Navegacao
// ---------------------------------------------------------------------------

const META: Record<string, { t: string; s: string }> = {
  dashboard: { t: 'Dashboard', s: 'Visão geral da unidade' },
  salas: { t: 'Salas', s: 'Cadastre e gerencie as salas' },
  turmas: { t: 'Turmas', s: 'Cadastre e gerencie turmas' },
  reservas: { t: 'Reservas', s: 'Reservas recorrentes de salas' },
  instrutores: { t: 'Instrutores', s: 'Instrutores desta unidade' },
  mapa: { t: 'Mapa de Salas', s: 'Ocupação atual das salas' },
  solicitacoes: { t: 'Solicitações', s: 'Pedidos de sala dos instrutores' },
  notifs: { t: 'Notificações', s: 'Avisos recebidos' },
  calendario: {
    t: 'Calendário de Reservas',
    s: 'Visualize reservas por data e turno',
  },
};

/** Navega entre as secoes do painel. */
export function ir(aba: string): void {
  document.querySelectorAll<HTMLElement>('.pg').forEach((p) => {
    p.classList.remove('ativa');
    p.style.display = 'none';
  });
  const pg = tryById(`pg-${aba}`);
  if (pg !== null) {
    pg.classList.add('ativa');
    pg.style.display = 'block';
  }
  document.querySelectorAll<HTMLElement>('.sb-btn').forEach((b) => b.classList.remove('ativo'));
  const btn = tryById(`nav-${aba}`);
  if (btn !== null) btn.classList.add('ativo');

  const m = META[aba] ?? {};
  setText('tbTitle', m.t ?? aba);
  setText('tbSub', m.s ?? '');

  if (aba === 'dashboard') rdDash();
  if (aba === 'salas') rdSalas();
  if (aba === 'turmas') rdTurmas();
  if (aba === 'reservas') rdReservas();
  if (aba === 'instrutores') rdInstrutores();
  if (aba === 'mapa') {
    popularFiltrosMapa();
    rdMapa();
  }
  if (aba === 'solicitacoes') rdSolics();
  if (aba === 'notifs') rdNotifs();
  if (aba === 'calendario') rdCalendario();
}

function setText(id: string, valor: string | number): void {
  const el = tryById(id);
  if (el !== null) el.textContent = String(valor);
}

function renderDashboardEstado(): void {
  const pg = tryById<HTMLElement>('pg-dashboard');
  const view = dashboardViewModel(dashboardEstado);
  if (pg === null) return;
  pg.dataset['dashboardState'] = dashboardEstado;
  pg.setAttribute('aria-busy', String(dashboardEstado === 'carregando'));
  setText('stSalas', view.salas);
  setText('stTurmas', view.turmasAtivas);
  setText('stRes', view.reservas);
  setText('stSol', view.solicitacoesPendentes);
  const aviso = tryById<HTMLElement>('dashboardLoadMessage');
  if (aviso !== null) {
    aviso.textContent = view.mensagem ?? '';
    aviso.hidden = view.mensagem === null;
  }
}

/** Turnos disponiveis de uma sala; cai para os 3 turnos quando vazio. */
function turnosSalaReserva(salaId: number | string | null): Turno[] {
  const sala = salaId ? getSalaById(parseInt(String(salaId), 10)) : null;
  const turnos = (sala ? (sala.turnos ?? sala.turnosDisponiveis ?? []) : []) as Turno[];
  return turnos.length ? turnos : TURNOS.slice();
}

/** Popula o `<select>` de turno conforme os turnos da sala escolhida. */
function popularTurnosReserva(salaId: number | string | null, preferido: string): void {
  const sel = tryById<HTMLSelectElement>('mRTurno');
  if (sel === null) return;
  const turnos = turnosSalaReserva(salaId);
  sel.innerHTML = '';
  turnos.forEach((t) => {
    const o = document.createElement('option');
    o.value = t;
    o.textContent = t;
    sel.appendChild(o);
  });
  byId<HTMLSelectElement>('mRTurno').value = turnos.includes(preferido as Turno)
    ? preferido
    : turnos[0];
}

/** Converte uma lista de datas ISO nos dias da semana correspondentes. */
function diasSemanaDeDatas(datas: string[] | null | undefined): DiaSemana[] {
  const dias: DiaSemana[] = [];
  (datas || []).forEach((data) => {
    const p = String(data || '')
      .split('-')
      .map(Number);
    if (p.length !== 3 || !p[0] || !p[1] || !p[2]) return;
    const d = (['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sab'] as DiaSemana[])[
      new Date(p[0], p[1] - 1, p[2]).getDay()
    ];
    if (!dias.includes(d)) dias.push(d);
  });
  return dias;
}

// ---------------------------------------------------------------------------
// Dashboard
// ---------------------------------------------------------------------------

function rdDash(): void {
  if (dashboardEstado === 'carregando' || dashboardEstado === 'erro') {
    renderDashboardEstado();
    return;
  }
  const indicadores = calcularIndicadoresDashboard(uid(), getSalas(), getTurmas(), getReservas(), getSolics());
  const view = dashboardViewModel(dashboardEstado, indicadores);
  setText('stSalas', view.salas);
  setText('stTurmas', view.turmasAtivas);
  setText('stRes', view.reservas);
  setText('stSol', view.solicitacoesPendentes);
  const aviso = tryById<HTMLElement>('dashboardLoadMessage');
  if (aviso !== null) {
    aviso.textContent = view.mensagem ?? '';
    aviso.hidden = view.mensagem === null;
  }

  const tb = byId('tbDash');
  const turmas = getTurmas().filter((t) => mesmaUnidadeDashboard(t.unidadeId, uid()));
  const rec = turmas
    .slice()
    .sort((a, b) => b.id - a.id)
    .slice(0, 6);
  if (!rec.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="5">Nenhuma turma cadastrada.</td></tr>';
    return;
  }
  tb.innerHTML = rec
    .map((t) => {
      const inst = t.instrutorId ? getUserById(t.instrutorId) : null;
      return (
        '<tr><td class="mono"><strong>' +
        esc(t.nome) +
        '</strong></td>' +
        '<td>' +
        esc(t.curso) +
        '</td>' +
        '<td>' +
        esc(inst ? inst.nome : '—') +
        '</td>' +
        '<td>' +
        htmlStatus(t) +
        '</td>' +
        '<td style="font-size:.82rem">' +
        fmtData(t.dataInicio) +
        ' → ' +
        fmtData(t.dataFim) +
        '</td></tr>'
      );
    })
    .join('');
}

// ---------------------------------------------------------------------------
// Salas
// ---------------------------------------------------------------------------

const cfgSalasCoord: ConfigBarraFiltros = {
  busca: { id: 'buscarSalaCoord', placeholder: 'Pesquisar sala por nome ou tipo…' },
  filtros: [
    {
      id: 'filtTipoSalaC',
      label: 'Tipo',
      campo: 'tipo',
      opcoes: [
        { value: 'Laboratório de Informática', label: 'Lab. Informática' },
        { value: 'Laboratório de Gastronomia', label: 'Lab. Gastronomia' },
        { value: 'Laboratório de Enfermagem', label: 'Lab. Enfermagem' },
        { value: 'Laboratório de Estética', label: 'Lab. Estética' },
        { value: 'Laboratório de Ciências', label: 'Lab. Ciências' },
        { value: 'Sala de Aula comum', label: 'Sala Comum' },
        { value: 'Auditório', label: 'Auditório' },
        { value: 'Sala de Reunião', label: 'Sala Reunião' },
        { value: 'Sala de Videoconferência', label: 'Videoconf.' },
      ],
    },
  ],
};

export function rdSalas(): void {
  const cont = tryById('searchSalasCoord');
  if (cont !== null && !cont.innerHTML) {
    montarBarraPesquisaFiltros('searchSalasCoord', cfgSalasCoord, renderSalasCoord);
  }
  renderSalasCoord();
}

function renderSalasCoord(): void {
  const vals = lerFiltros(cfgSalasCoord);
  let list = getSalasByUnidade(uid() as number);
  list = filtrarLista(list, vals['_busca'], ['nome', 'tipo', 'andar', 'bloco']);
  if (vals['tipo']) list = list.filter((s) => s.tipo === vals['tipo']);

  setText('countSalasCoord', `${list.length} sala(s)`);
  const tb = byId('tbSalas');
  if (!list.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="7">Nenhuma sala encontrada.</td></tr>';
    return;
  }
  tb.innerHTML = list
    .map((s) => {
      const turnos = (s.turnos ?? s.turnosDisponiveis ?? [])
        .map((t) => `<span class="bdg bdg-primary">${esc(t)}</span>`)
        .join(' ');
      return (
        '<tr><td><strong>' +
        esc(s.nome) +
        '</strong></td>' +
        '<td>' +
        esc(s.andar || '—') +
        '</td>' +
        '<td>' +
        esc(s.bloco || '—') +
        '</td>' +
        '<td>' +
        s.capacidade +
        ' pess.</td>' +
        '<td>' +
        esc(s.tipo) +
        '</td>' +
        '<td>' +
        turnos +
        '</td>' +
        '<td><div class="td-actions">' +
        '<button class="btn btn-ghost btn-sm" data-action="abrirSala" data-arg="' +
        s.id + '">Editar</button>' +
        '<button class="btn btn-danger btn-sm" data-action="excluirSala" data-arg="' +
        s.id + '">Excluir</button>' +
        '</div></td></tr>'
      );
    })
    .join('');
}

/** Abre o modal de criacao/edicao de sala. */
export function abrirSala(id: number | null = null): void {
  editSalaId = id || null;
  const s = id ? getSalaById(id) : null;
  setText('mSTit', id ? 'Editar Sala' : 'Nova Sala');
  byId<HTMLInputElement>('mSNome').value = s ? s.nome : '';
  byId<HTMLInputElement>('mSCap').value = s ? String(s.capacidade ?? '') : '';
  byId<HTMLInputElement>('mSTipo').value = s ? s.tipo : '';
  byId<HTMLInputElement>('mSAndar').value = s ? s.andar || '' : '';
  byId<HTMLInputElement>('mSBloco').value = s ? s.bloco || '' : '';

  const cont = byId('mSTurnos');
  cont.innerHTML = '';
  TURNOS.forEach((t) => {
    const c = document.createElement('div');
    c.className = 'chip' + (s && (s.turnos ?? []).includes(t) ? ' ativo' : '');
    c.dataset['v'] = t;
    c.textContent = t;
    c.onclick = () => c.classList.toggle('ativo');
    cont.appendChild(c);
  });
  fmsgHide('mSMsg');
  modalAbrir('modalSala');
}

/** Persiste a sala criada/editada. */
export async function salvarSala(): Promise<void> {
  const nome = byId<HTMLInputElement>('mSNome').value.trim();
  const cap = parseInt(byId<HTMLInputElement>('mSCap').value, 10);
  const tipo = byId<HTMLInputElement>('mSTipo').value.trim();
  const andar = byId<HTMLInputElement>('mSAndar').value.trim();
  const bloco = byId<HTMLInputElement>('mSBloco').value.trim();
  const turnos = Array.from(
    document.querySelectorAll<HTMLElement>('#mSTurnos .chip.ativo'),
  ).map((c) => c.dataset['v'] as Turno);

  if (!nome || !cap || !tipo) {
    fmsg('mSMsg', 'erro', 'Preencha nome, capacidade e tipo.');
    return;
  }
  if (turnos.length === 0) {
    fmsg('mSMsg', 'erro', 'Selecione ao menos um turno da sala.');
    return;
  }
  const dados: NovoSala = {
    nome,
    capacidade: cap,
    tipo,
    andar,
    bloco,
    turnos,
    turnosDisponiveis: turnos,
    unidadeId: unidadePadrao(),
  };
  try {
    if (editSalaId) {
      await updSalaAsync(editSalaId, dados);
      toast('Sala atualizada!', 'ok');
    } else {
      await addSalaAsync(dados);
      toast('Sala cadastrada!', 'ok');
    }
  } catch {
    toast('Sala mantida localmente, aguardando sincronização.', 'aviso');
    return;
  }
  modalFechar('modalSala');
  rdSalas();
  rdMapa();
}

/** Exclui uma sala, bloqueando quando existem reservas vinculadas. */
export async function excluirSala(id: number): Promise<void> {
  const s = getSalaById(id);
  if (!s) return;
  if (getReservas().filter((r) => r.salaId === id).length > 0) {
    toast('Sala tem reservas. Remova-as primeiro.', 'erro');
    return;
  }
  if (!confirm(`Excluir "${s.nome}"?`)) return;
  try {
    await delSalaAsync(id);
    toast('Sala excluída.', 'aviso');
  } catch {
    toast('Exclusão pendente de sincronização.', 'aviso');
  }
  rdSalas();
}

// ---------------------------------------------------------------------------
// Turmas
// ---------------------------------------------------------------------------

const cfgTurmasCoord: ConfigBarraFiltros = {
  busca: { id: 'buscarTurmaCoord', placeholder: 'Pesquisar por código, curso ou instrutor…' },
  filtros: [
    {
      id: 'filtTurnoTC',
      label: 'Turno',
      campo: 'turno',
      opcoes: [
        { value: 'Matutino', label: 'Matutino' },
        { value: 'Vespertino', label: 'Vespertino' },
        { value: 'Noturno', label: 'Noturno' },
      ],
    },
    {
      id: 'filtStatusTC',
      label: 'Status',
      campo: '_status',
      opcoes: [
        { value: 'ativa', label: 'Ativa' },
        { value: 'iminente', label: 'Iminente' },
        { value: 'posterior', label: 'Posterior' },
        { value: 'encerrada', label: 'Encerrada' },
      ],
    },
  ],
};

type TurmaCoord = ReturnType<typeof getTurmas>[number] & { _status: string };

export function rdTurmas(): void {
  const cont = tryById('searchTurmasCoord');
  if (cont !== null && !cont.innerHTML) {
    montarBarraPesquisaFiltros('searchTurmasCoord', cfgTurmasCoord, renderTurmasCoord);
  }
  renderTurmasCoord();
}

function renderTurmasCoord(): void {
  const vals = lerFiltros(cfgTurmasCoord);
  let list: TurmaCoord[] = getTurmas()
    .filter((t) => t.unidadeId === uid())
    .map((t) => ({ ...t, _status: calcStatus(t) }));
  list = filtrarLista(list, vals['_busca'], [
    'nome',
    'curso',
    (t) => {
      const i = t.instrutorId ? getUserById(t.instrutorId) : null;
      return i ? i.nome : '';
    },
  ]);
  if (vals['turno']) list = list.filter((t) => t.turno === vals['turno']);
  if (vals['_status']) list = list.filter((t) => t._status === vals['_status']);
  list.sort((a, b) => String(a.dataInicio).localeCompare(String(b.dataInicio)));

  setText('countTurmasCoord', `${list.length} turma(s)`);
  const tb = byId('tbTurmas');
  if (!list.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="8">Nenhuma turma encontrada.</td></tr>';
    return;
  }
  tb.innerHTML = list
    .map((t) => {
      const inst = t.instrutorId ? getUserById(t.instrutorId) : null;
      return (
        '<tr><td class="mono"><strong>' +
        esc(t.nome) +
        '</strong></td>' +
        '<td>' +
        esc(t.curso) +
        '</td>' +
        '<td><span class="bdg bdg-primary">' +
        esc(t.turno) +
        '</span></td>' +
        '<td>' +
        esc(inst ? inst.nome : '—') +
        '</td>' +
        '<td>' +
        fmtData(t.dataInicio) +
        '</td><td>' +
        fmtData(t.dataFim) +
        '</td>' +
        '<td>' +
        htmlStatus(t) +
        '</td>' +
        '<td><div class="td-actions">' +
        '<button class="btn btn-ghost btn-sm" data-action="abrirTurma" data-arg="' +
        t.id + '">Editar</button>' +
        '<button class="btn btn-danger btn-sm" data-action="excluirTurma" data-arg="' +
        t.id + '">Excluir</button>' +
        '</div></td></tr>'
      );
    })
    .join('');
}

/** Abre o modal de criacao/edicao de turma. */
export function abrirTurma(id: number | null = null): void {
  editTurmaId = id || null;
  const t = id ? getTurmaById(id) : null;
  setText('mTTit', id ? 'Editar Turma' : 'Nova Turma');
  byId<HTMLInputElement>('mTCod').value = t ? t.nome : '';
  byId<HTMLInputElement>('mTCurso').value = t ? t.curso : '';
  byId<HTMLSelectElement>('mTTurno').value = t ? t.turno : 'Matutino';
  byId<HTMLInputElement>('mTIni').value = t ? t.dataInicio || '' : '';
  byId<HTMLInputElement>('mTFim').value = t ? t.dataFim || '' : '';

  const sel = byId<HTMLSelectElement>('mTInst');
  sel.innerHTML = '<option value="">— Sem instrutor —</option>';
  getUsersByPerfil('instrutor')
    .filter((u) => u.unidadeId === uid())
    .forEach((u) => {
      const o = document.createElement('option');
      o.value = String(u.id);
      o.textContent = u.nome;
      if (t && t.instrutorId === u.id) o.selected = true;
      sel.appendChild(o);
    });
  fmsgHide('mTMsg');
  modalAbrir('modalTurma');
}

/** Persiste a turma criada/editada. */
export async function salvarTurma(): Promise<void> {
  const nome = byId<HTMLInputElement>('mTCod').value.trim();
  const curso = byId<HTMLInputElement>('mTCurso').value.trim();
  const turno = byId<HTMLSelectElement>('mTTurno').value;
  const ini = byId<HTMLInputElement>('mTIni').value;
  const fim = byId<HTMLInputElement>('mTFim').value;
  const instId = parseInt(byId<HTMLSelectElement>('mTInst').value, 10) || null;

  if (!nome || !curso || !ini || !fim) {
    fmsg('mTMsg', 'erro', 'Preencha todos os campos obrigatórios.');
    return;
  }
  if (fim < ini) {
    fmsg('mTMsg', 'erro', 'Data fim deve ser posterior ao início.');
    return;
  }
  const dados = {
    nome,
    curso,
    turno,
    dataInicio: ini,
    dataFim: fim,
    instrutorId: instId,
    unidadeId: unidadePadrao(),
  };
  try {
    if (editTurmaId) {
      await updTurmaAsync(editTurmaId, dados);
      toast('Turma atualizada!', 'ok');
    } else {
      await addTurmaAsync(dados);
      toast('Turma cadastrada!', 'ok');
    }
  } catch {
    toast('Turma mantida localmente, aguardando sincronização.', 'aviso');
    return;
  }
  modalFechar('modalTurma');
  rdTurmas();
}

/** Exclui uma turma e, em cascata no cliente, as reservas vinculadas. */
export async function excluirTurma(id: number): Promise<void> {
  const t = getTurmaById(id);
  if (!t) return;
  if (!confirm(`Excluir turma "${t.nome}"?`)) return;
  try {
    await delTurmaAsync(id);
  } catch {
    toast('Exclusão da turma pendente de sincronização.', 'aviso');
    return;
  }
  // As reservas vinculadas já foram removidas e enfileiradas em cascata por
  // `delTurmaAsync`; aqui só confirmamos a remoção já processada.
  toast('Turma excluída.', 'aviso');
  rdTurmas();
}

// ---------------------------------------------------------------------------
// Reservas
// ---------------------------------------------------------------------------

const cfgResCoord: ConfigBarraFiltros = {
  busca: { id: 'buscarResCoord', placeholder: 'Pesquisar por sala, turma…' },
  filtros: [
    {
      id: 'filtTurnoRC',
      label: 'Turno',
      campo: 'turno',
      opcoes: [
        { value: 'Matutino', label: 'Matutino' },
        { value: 'Vespertino', label: 'Vespertino' },
        { value: 'Noturno', label: 'Noturno' },
      ],
    },
  ],
};

export function rdReservas(): void {
  const cont = tryById('searchResCoord');
  if (cont !== null && !cont.innerHTML) {
    montarBarraPesquisaFiltros('searchResCoord', cfgResCoord, renderResCoord);
  }
  renderResCoord();
}

function renderResCoord(): void {
  const vals = lerFiltros(cfgResCoord);
  let list = getReservas().filter((r) => r.unidadeId === uid());
  list = filtrarLista(list, vals['_busca'], [
    (r) => {
      const s = getSalaById(r.salaId);
      return s ? s.nome : '';
    },
    (r) => {
      const t = getTurmaById(r.turmaId);
      return t ? t.nome : '';
    },
    'turno',
  ]);
  if (vals['turno']) list = list.filter((r) => r.turno === vals['turno']);
  list.sort((a, b) => String(a.dataInicio).localeCompare(String(b.dataInicio)));

  setText('countResCoord', `${list.length} reserva(s)`);
  const tb = byId('tbReservas');
  if (!list.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="8">Nenhuma reserva encontrada.</td></tr>';
    return;
  }
  tb.innerHTML = list
    .map((r) => {
      const sala = getSalaById(r.salaId);
      const turma = r.turmaId ? getTurmaById(r.turmaId) : null;
      const st = r.avulsa ? 'ativa' : turma ? calcStatus(turma) : 'encerrada';
      const horario =
        r.horaInicio && r.horaFim
          ? '<div style="font-size:.72rem;color:var(--text3)"><i class="ph ph-clock"></i> ' +
            r.horaInicio +
            ' - ' +
            r.horaFim +
            '</div>'
          : '';
      const turmaLabel = r.avulsa
        ? '<span class="bdg bdg-amber">Sem turma</span>'
        : esc(turma ? turma.nome : '—');
      return (
        '<tr><td><strong>' +
        esc(sala ? sala.nome : '—') +
        '</strong></td>' +
        '<td class="mono">' +
        turmaLabel +
        '</td>' +
        '<td><span class="bdg bdg-primary">' +
        esc(r.turno) +
        '</span></td>' +
        '<td style="font-size:.78rem">' +
        (r.diasSemana ?? []).map((d) => d.toUpperCase()).join(', ') +
        '</td>' +
        '<td style="font-size:.82rem">' +
        fmtData(r.dataInicio) +
        ' → ' +
        fmtData(r.dataFim) +
        horario +
        '</td>' +
        '<td><span class="st st-' +
        esc(st) +
        '">' +
        esc(labelStatus(st)) +
        '</span></td>' +
        '<td><div class="td-actions">' +
        '<button class="btn btn-ghost btn-sm" data-action="abrirReserva" data-arg="' +
        r.id + '">Editar</button>' +
        '<button class="btn btn-danger btn-sm" data-action="excluirReserva" data-arg="' +
        r.id + '">Excluir</button>' +
        '</div></td></tr>'
      );
    })
    .join('');
}

/** Abre o modal de criacao/edicao de reserva. */
export function abrirReserva(id: number | null = null): void {
  editReservaId = id || null;
  const reserva = id ? getReservaById(id) : null;

  const titulo = tryById('mrTitulo');
  if (titulo !== null) titulo.textContent = id ? 'Editar Reserva' : 'Nova Reserva';

  const btnSalvar = document.querySelector('#modalRes .btn-primary');
  if (btnSalvar !== null) btnSalvar.textContent = id ? 'Salvar Alterações' : 'Criar Reserva';

  const selS = byId<HTMLSelectElement>('mRSala');
  selS.innerHTML = '<option value="">— Selecione a sala —</option>';
  getSalasByUnidade(uid() as number).forEach((s) => {
    const o = document.createElement('option');
    o.value = String(s.id);
    o.textContent = `${s.nome} (${s.tipo})`;
    if (reserva && reserva.salaId === s.id) o.selected = true;
    selS.appendChild(o);
  });
  selS.onchange = () => {
    popularTurnosReserva(selS.value, byId<HTMLSelectElement>('mRTurno').value);
  };

  const selT = byId<HTMLSelectElement>('mRTurma');
  const isAvulsa = !!(reserva && reserva.avulsa);
  selT.innerHTML =
    '<option value="">' +
    (isAvulsa ? '— Sem turma vinculada —' : '— Selecione a turma —') +
    '</option>';
  selT.disabled = isAvulsa;
  selT.style.opacity = isAvulsa ? '.5' : '';
  if (!isAvulsa) {
    getTurmas()
      .filter(
        (t) =>
          t.unidadeId === uid() &&
          (calcStatus(t) !== 'encerrada' || (!!reserva && reserva.turmaId === t.id)),
      )
      .forEach((t) => {
        const o = document.createElement('option');
        o.value = String(t.id);
        o.textContent = `${t.nome} — ${t.curso}`;
        o.dataset['ini'] = t.dataInicio || '';
        o.dataset['fim'] = t.dataFim || '';
        o.dataset['turno'] = String(t.turno);
        if (reserva && reserva.turmaId === t.id) o.selected = true;
        selT.appendChild(o);
      });
    selT.onchange = () => {
      const o = selT.options[selT.selectedIndex];
      const ini = o ? o.dataset['ini'] : undefined;
      const fim = o ? o.dataset['fim'] : undefined;
      const turnoOpt = o ? o.dataset['turno'] : undefined;
      if (o && ini) {
        byId<HTMLInputElement>('mRIni').value = ini;
        byId<HTMLInputElement>('mRFim').value = String(fim ?? '');
        popularTurnosReserva(byId<HTMLSelectElement>('mRSala').value, String(turnoOpt ?? ''));
      }
    };
  }

  const cont = byId('mRDias');
  cont.innerHTML = '';
  DIAS.forEach((d) => {
    const c = document.createElement('div');
    c.className =
      'chip' +
      (reserva && Array.isArray(reserva.diasSemana) && reserva.diasSemana.includes(d.v)
        ? ' ativo'
        : '');
    c.dataset['v'] = d.v;
    c.textContent = d.l;
    c.onclick = () => c.classList.toggle('ativo');
    cont.appendChild(c);
  });

  if (reserva) {
    popularTurnosReserva(reserva.salaId, String(reserva.turno));
    byId<HTMLInputElement>('mRIni').value = reserva.dataInicio || '';
    byId<HTMLInputElement>('mRFim').value = reserva.dataFim || '';
  } else {
    popularTurnosReserva(byId<HTMLSelectElement>('mRSala').value, 'Matutino');
    byId<HTMLInputElement>('mRIni').value = '';
    byId<HTMLInputElement>('mRFim').value = '';
  }

  fmsgHide('mRMsg');
  modalAbrir('modalRes');
}

/** Persiste a reserva criada/editada, validando turno, turma e conflitos. */
export async function salvarReserva(): Promise<void> {
  const salaId = parseInt(byId<HTMLSelectElement>('mRSala').value, 10);
  const turmaId = parseInt(byId<HTMLSelectElement>('mRTurma').value, 10);
  const turno = byId<HTMLSelectElement>('mRTurno').value;
  const ini = byId<HTMLInputElement>('mRIni').value;
  const fim = byId<HTMLInputElement>('mRFim').value;
  const dias = Array.from(
    document.querySelectorAll<HTMLElement>('#mRDias .chip.ativo'),
  ).map((c) => c.dataset['v'] as DiaSemana);

  const editando = !!editReservaId;
  const reservaAtual = editando ? getReservaById(editReservaId as number) : null;
  const isAvulsaEdit = !!(reservaAtual && reservaAtual.avulsa);

  if (!salaId || !ini || !fim || !dias.length || (!turmaId && !isAvulsaEdit)) {
    fmsg('mRMsg', 'erro', 'Preencha todos os campos e selecione ao menos um dia.');
    return;
  }
  const turnosSala = turnosSalaReserva(salaId);
  if (!turnosSala.includes(turno as Turno)) {
    fmsg(
      'mRMsg',
      'erro',
      `A sala selecionada nao atende o turno ${turno}.`,
    );
    return;
  }
  if (turmaId) {
    const turma = getTurmaById(turmaId);
    if (turma) {
      if (fim > String(turma.dataFim)) {
        fmsg(
          'mRMsg',
          'erro',
          `Data fim (${fmtData(fim)}) ultrapassa o fim da turma (${fmtData(turma.dataFim)}).`,
        );
        return;
      }
      if (ini < String(turma.dataInicio)) {
        fmsg(
          'mRMsg',
          'erro',
          `Data início (${fmtData(ini)}) é anterior ao início da turma (${fmtData(turma.dataInicio)}).`,
        );
        return;
      }
    }
  }

  const cf = checarConflito(salaId, turno, dias, ini, fim, editReservaId);
  if (cf) {
    fmsg('mRMsg', 'erro', cf);
    return;
  }

  const reservadoPorId = sess ? sess.id : null;
  try {
   if (editReservaId) {
    const updDados: Parameters<typeof updReservaAsync>[1] = {
      salaId,
      turno,
      diasSemana: dias,
      dataInicio: ini,
      dataFim: fim,
      reservadoPorId,
      unidadeId: unidadePadrao(),
    };
    if (!isAvulsaEdit) updDados.turmaId = turmaId;
    await updReservaAsync(editReservaId, updDados);
    toast('Reserva atualizada!', 'ok');
  } else {
    await addReservaAsync({
      salaId,
      turmaId,
      turno,
      diasSemana: dias,
      dataInicio: ini,
      dataFim: fim,
      reservadoPorId,
      unidadeId: unidadePadrao(),
    });
    toast('Reserva criada!', 'ok');
  }
  } catch {
    toast('Reserva mantida localmente, aguardando sincronização.', 'aviso');
    return;
  }
  editReservaId = null;
  modalFechar('modalRes');
  rdReservas();
  refreshMapaCoord();
}

/** Exclui uma reserva; reservas originadas por solicitacao recusam a solicitacao. */
export async function excluirReserva(id: number): Promise<void> {
  if (!confirm('Excluir esta reserva?')) return;
  const r = getReservaById(id);
  const vinculada = r && r.avulsa && r.solicId;
  if (vinculada) {
    try {
      const solicitacao = await updSolicAsync(r.solicId as number, { status: 'recusada' });
      if (!solicitacao) {
        toast('Não foi possível localizar a Solicitação. A reserva não foi excluída.', 'erro');
        return;
      }
    } catch (erro) {
      if (erro instanceof SincronizacaoPendenteError) {
        toast('A recusa da Solicitação aguarda sincronização. A reserva não foi excluída.', 'aviso');
      } else if (ehRejeicaoDefinitiva(erro)) {
        const detalhe = erro.status === 409 ? ` Motivo: ${erro.message}` : '';
        toast(`A Solicitação foi recusada pelo servidor. A reserva não foi excluída.${detalhe}`, 'erro');
      } else {
        toast('Não foi possível recusar a Solicitação. A reserva não foi excluída.', 'erro');
      }
      return;
    }
  }
  try {
    await delReservaAsync(id);
    toast(vinculada ? 'Solicitação recusada e reserva excluída.' : 'Reserva excluída.', 'aviso');
  } catch (erro) {
    if (vinculada && erro instanceof SincronizacaoPendenteError) {
      toast('Solicitação recusada, mas a exclusão da reserva aguarda sincronização.', 'aviso');
    } else if (vinculada && ehRejeicaoDefinitiva(erro)) {
      toast('Solicitação recusada, mas o servidor rejeitou a exclusão da reserva.', 'erro');
    } else {
      toast('Exclusão da reserva pendente de sincronização.', 'aviso');
    }
  }
  rdReservas();
  refreshMapaCoord();
}

// ---------------------------------------------------------------------------
// Instrutores e atribuicao de turmas
// ---------------------------------------------------------------------------

const cfgInstCoord: ConfigBarraFiltros = {
  busca: { id: 'buscarInstCoord', placeholder: 'Pesquisar instrutor por nome ou e-mail…' },
  filtros: [],
};

export function rdInstrutores(): void {
  const cont = tryById('searchInstCoord');
  if (cont !== null && !cont.innerHTML) {
    montarBarraPesquisaFiltros('searchInstCoord', cfgInstCoord, renderInstCoord);
  }
  renderInstCoord();
}

function renderInstCoord(): void {
  const vals = lerFiltros(cfgInstCoord);
  let list = getUsersByPerfil('instrutor').filter((u) => u.unidadeId === uid());
  list = filtrarLista(list, vals['_busca'], ['nome', 'email']);

  setText('countInstCoord', `${list.length} instrutor(es)`);
  const tb = byId('tbInst');
  if (!list.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="4">Nenhum instrutor encontrado.</td></tr>';
    return;
  }
  tb.innerHTML = list
    .map((u) => {
      const turmas = getTurmas().filter(
        (t) => t.instrutorId === u.id && t.unidadeId === uid(),
      );
      const tHtml = turmas.length
        ? turmas
            .map(
              (t) =>
                '<span class="st st-' +
                calcStatus(t) +
                '" style="margin-right:4px">' +
                esc(t.nome) +
                '</span>',
            )
            .join('')
        : '<span class="txt3">Nenhuma</span>';
      return (
        '<tr><td><strong>' +
        esc(u.nome) +
        '</strong></td><td class="mono">' +
        esc(u.email) +
        '</td>' +
        '<td>' +
        tHtml +
        '</td>' +
        '<td><button class="btn btn-ghost btn-sm" data-action="abrirAtrib" data-arg="' +
        u.id + '">Atribuir Turmas</button></td></tr>'
      );
    })
    .join('');
}

// --- Atribuição de turmas ao instrutor (modal) -------------------
// Estado do modal: snapshot das turmas da unidade, seleção atual e filtros.
// O resumo é derivado desses dados a cada mudança (nenhum estado duplicado).

let atribInstId = 0;
let atribTurmas: Turma[] = [];
let atribSel = new Set<number>();
let atribBuscaValor = '';
let atribEncerradasOn = false;
let atribSalvando = false;
let atribPendentes = new Set<number>();

/** Lista de mudanças pendentes: atribuir, transferir (de quem) e remover. */
function mudancasAtrib(): { atribuir: number[]; transferir: Array<[number, string]>; remover: number[] } {
  const atribuir: number[] = [];
  const transferir: Array<[number, string]> = [];
  const remover: number[] = [];
  for (const t of atribTurmas) {
    if (calcStatus(t) === 'encerrada') continue; // encerradas ficam desabilitadas: nunca mudam
    const id = Number(t.id);
    const base = t.instrutorId ?? null;
    const marcada = atribSel.has(id);
    if (marcada && base === null) {
      atribuir.push(id);
    } else if (marcada && base !== null && base !== atribInstId) {
      const outro = getUserById(base);
      transferir.push([id, outro ? outro.nome : 'outro instrutor']);
    } else if (!marcada && base === atribInstId) {
      remover.push(id);
    }
  }
  return { atribuir, transferir, remover };
}

/**
 * Filtra a fila de sincronização para o modal: retorna os ids de turmas da
 * unidade que possuem operação **realmente pendente** de sincronização
 * (rede/5xx) do usuário autenticado. Operações rejeitadas (4xx) ficam de fora
 * (são reconciliadas no save); idem operações de outros usuários, de outras
 * unidades e legadas sem identidade verificável. Leitura pura — não altera a
 * fila nem as operações de terceiros.
 */
export function filtrarPendentesAtrib(
  lista: unknown,
  idsDaUnidade: ReadonlySet<number>,
  userId: number | undefined,
): Set<number> {
  const out = new Set<number>();
  if (!Array.isArray(lista)) return out;
  // Sem sessão identificável (ou id inválido): nada é exibido — não se
  // assumem pendências de identidade desconhecida.
  if (typeof userId !== 'number' || !Number.isSafeInteger(userId)) return out;
  for (const bruto of lista) {
    const op = bruto as Partial<SyncPendente> | null;
    if (!op || op.estado === 'rejeitada') continue; // rejeitadas: reconciliadas no save
    if (!isSyncPendenteOwnedBy(op as SyncPendente, userId)) continue; // só do usuário atual (exclui legadas)
    const turmas = op.payload?.alteracoes?.turmas;
    if (!Array.isArray(turmas)) continue;
    for (const t of turmas) {
      const id = Number((t as { id?: unknown })?.id);
      if (Number.isFinite(id) && idsDaUnidade.has(id)) out.add(id);
    }
  }
  return out;
}

/** Lê (somente) a fila persistida e devolve as turmas da unidade com
 *  operação pendente do usuário autenticado. */
function carregarPendentesAtrib(): Set<number> {
  try {
    const raw = localStorage.getItem('sn_v6_sync_pendentes');
    if (!raw) return new Set();
    const sessao = getSessao();
    return filtrarPendentesAtrib(
      JSON.parse(raw),
      new Set(atribTurmas.map((t) => Number(t.id))),
      sessao?.id,
    );
  } catch {
    /* fila/sessão ilegível: ignora, sem quebrar a renderização */
    return new Set();
  }
}

/** Atualiza o resumo dinâmico e o estado do botão "Atribuir". */
function atualizarResumoAtrib(): void {
  const { atribuir, transferir, remover } = mudancasAtrib();
  const temMudanca = atribuir.length + transferir.length + remover.length > 0;
  const linhas: string[] = [];
  if (atribuir.length) {
    linhas.push(atribuir.length === 1 ? '1 turma será atribuída' : `${atribuir.length} turmas serão atribuídas`);
  }
  if (transferir.length) {
    const nomes = Array.from(new Set(transferir.map(([, nome]) => nome))).join(', ');
    linhas.push(
      transferir.length === 1
        ? `1 será transferida de ${nomes}`
        : `${transferir.length} serão transferidas de ${nomes}`,
    );
  }
  if (remover.length) {
    linhas.push(remover.length === 1 ? '1 será removida' : `${remover.length} serão removidas`);
  }
  // Visibilidade de operações pendentes (rede/5xx) que ainda não foram
  // confirmadas pelo servidor: não confundir com operação concluída.
  const pendentesNomes = [...atribPendentes]
    .map((id) => atribTurmas.find((t) => Number(t.id) === id)?.nome)
    .filter((n): n is string => !!n);
  if (pendentesNomes.length) {
    linhas.push('Pendente de sincronização: ' + pendentesNomes.join(', '));
  }
  const sum = tryById('mASumario');
  if (sum) {
    sum.innerHTML = linhas.length
      ? linhas.map((l) => `<div>${esc(l)}</div>`).join('')
      : '<div class="txt3">Nenhuma alteração.</div>';
  }
  const btn = tryById<HTMLButtonElement>('mAConfirmar');
  if (btn) btn.disabled = !temMudanca || atribSalvando;
}

/** Renderiza a lista (coluna única) aplicando busca e filtro de encerradas. */
function renderAtrib(): void {
  const cont = tryById('mATurmas');
  if (cont === null) return;
  if (!atribTurmas.length) {
    cont.innerHTML = '<div class="txt3">Nenhuma turma cadastrada nesta unidade.</div>';
    atualizarResumoAtrib();
    return;
  }
  const q = atribBuscaValor.trim().toLowerCase();
  const visiveis = atribTurmas.filter((t) => {
    if (calcStatus(t) === 'encerrada' && !atribEncerradasOn) return false;
    if (!q) return true;
    return `${t.nome} ${t.curso ?? ''}`.toLowerCase().includes(q);
  });
  if (!visiveis.length) {
    cont.innerHTML = '<div class="txt3">Nenhuma turma encontrada.</div>';
    atualizarResumoAtrib();
    return;
  }
  cont.innerHTML = visiveis
    .map((t) => {
      const id = Number(t.id);
      const encerrada = calcStatus(t) === 'encerrada';
      const base = t.instrutorId ?? null;
      const selo =
        base === atribInstId
          ? { cls: 'ok', txt: 'Atribuída' }
          : base !== null
            ? { cls: 'xfer', txt: 'Era de ' + (getUserById(base)?.nome ?? 'outro instrutor') }
            : { cls: 'none', txt: 'Sem instrutor' };
      const meta = [t.curso, t.turno].filter(Boolean).join(' · ');
      return (
        '<label class="atrib-item' + (encerrada ? ' is-encerrada' : '') + '">' +
        '<input type="checkbox" value="' +
        id +
        '"' +
        (atribSel.has(id) ? ' checked' : '') +
        (encerrada || atribSalvando ? ' disabled' : '') +
        ' data-change="atribToggle">' +
        '<span class="atrib-corpo">' +
        '<span class="atrib-nome">' +
        esc(t.nome) +
        '</span>' +
        '<span class="atrib-meta">' +
        esc(meta) +
        '</span>' +
        '</span>' +
        '<span class="atrib-selo ' +
        selo.cls +
        '">' +
        esc(selo.txt) +
        '</span>' +
        '</label>'
      );
    })
    .join('');
  atualizarResumoAtrib();
}

/** Abre o modal de atribuicao de turmas (multi-selecao). */
export function abrirAtrib(instId: number): void {
  atribInstId = instId;
  const inst = getUserById(instId);
  setText('mATit', 'Atribuir turmas a ' + (inst ? inst.nome : 'instrutor'));

  atribTurmas = getTurmas()
    .filter((t) => t.unidadeId === uid())
    .sort((a, b) => String(a.nome).localeCompare(String(b.nome)));
  atribSel = new Set(atribTurmas.filter((t) => t.instrutorId === instId).map((t) => Number(t.id)));
  atribBuscaValor = '';
  atribEncerradasOn = false;
  atribPendentes = carregarPendentesAtrib();
  const busca = tryById<HTMLInputElement>('mABusca');
  if (busca) busca.value = '';
  const enc = tryById<HTMLInputElement>('mAEncerradas');
  if (enc) enc.checked = false;

  renderAtrib();
  modalAbrir('modalAtrib');
}

export function atribBusca(valor: string): void {
  if (atribSalvando) return;
  atribBuscaValor = valor;
  renderAtrib();
}

/** Alterna a exibição de turmas encerradas (`data-change` no checkbox). */
export function atribEncerradas(on: boolean): void {
  if (atribSalvando) return;
  atribEncerradasOn = on;
  renderAtrib();
}

/** Marca/desmarca uma turma na lista (`data-change` em cada checkbox). */
export function atribToggle(inp: HTMLInputElement | null): void {
  if (atribSalvando || !inp) return;
  const id = Number(inp.value);
  if (!Number.isFinite(id)) return;
  if (inp.checked) atribSel.add(id);
  else atribSel.delete(id);
  atualizarResumoAtrib();
}

/** Resultado de uma operação individual do salvamento de atribuição. */
export interface ResultadoAtrib {
  ok: boolean;
  id: number;
  tipo: string;
  erro?: unknown;
}

/**
 * Classifica o retorno de `updTurmaAsync`: turma válida = sucesso confirmado;
 * `null` (turma não localizada no cache) = falha local — nenhuma requisição
 * foi feita, logo não é sucesso nem rejeição HTTP.
 */
export function resultadoDaAtualizacao(
  turma: Turma | null,
  id: number,
  tipo: string,
): ResultadoAtrib {
  return turma
    ? { ok: true, id, tipo }
    : { ok: false, id, tipo, erro: new Error('Turma não localizada no cache local.') };
}

/**
 * Classifica os resultados do salvamento nos quatro desfechos: sucesso
 * confirmado, pendência de sincronização (rede/5xx), rejeição definitiva do
 * servidor (4xx `ErroApi`) e falha local. Somente rejeições identificadas
 * como tais entram na reconciliação com o servidor.
 */
export function classificarResultadosAtrib(resultados: ResultadoAtrib[]): {
  concluidas: number;
  falhas: ResultadoAtrib[];
  pendentes: number;
  rejeitadas: number;
  locais: number;
  idsRejeitados: number[];
} {
  const falhas = resultados.filter((r) => !r.ok);
  const ehPendente = (r: ResultadoAtrib) => r.erro instanceof SincronizacaoPendenteError;
  const pendentes = falhas.filter(ehPendente);
  const rejeitadas = falhas.filter((r) => !ehPendente(r) && r.erro instanceof ErroApi);
  const locais = falhas.filter((r) => !ehPendente(r) && !(r.erro instanceof ErroApi));
  return {
    concluidas: resultados.length - falhas.length,
    falhas,
    pendentes: pendentes.length,
    rejeitadas: rejeitadas.length,
    locais: locais.length,
    idsRejeitados: rejeitadas.map((r) => r.id),
  };
}

/**
 * Bloqueio nativo (mouse E teclado) dos controles do modal durante o
 * salvamento: o atributo `disabled` impede foco e ativação por teclado, o que
 * `pointer-events: none` sozinho não garante. Turmas encerradas permanecem
 * desabilitadas em qualquer estado. Restaurável chamando com `false`.
 */
function bloquearControlesAtrib(bloqueando: boolean): void {
  const turmasEl = tryById('mATurmas');
  if (turmasEl) {
    turmasEl.classList.toggle('is-saving', bloqueando);
    turmasEl.setAttribute('aria-busy', String(bloqueando));
    for (const cb of turmasEl.querySelectorAll<HTMLInputElement>('input[type="checkbox"]')) {
      cb.disabled = bloqueando || cb.closest('.is-encerrada') !== null;
    }
  }
  const busca = tryById<HTMLInputElement>('mABusca');
  if (busca) busca.disabled = bloqueando;
  const enc = tryById<HTMLInputElement>('mAEncerradas');
  if (enc) enc.disabled = bloqueando;
}

/** Aplica as mudanças pendentes: atribui, transfere e remove atribuições. */
export async function salvarAtrib(): Promise<void> {
  if (atribSalvando) return;
  atribSalvando = true;
  const { atribuir, transferir, remover } = mudancasAtrib();
  if (!atribuir.length && !transferir.length && !remover.length) {
    atribSalvando = false;
    return;
  }

  const btn = tryById<HTMLButtonElement>('mAConfirmar');
  const sum = tryById('mASumario');
  if (btn) btn.disabled = true;
  bloquearControlesAtrib(true);
  if (sum) sum.innerHTML = '<div class="txt3">Salvando alterações…</div>';

  try {
    const ops: Array<Promise<ResultadoAtrib>> = [
      ...atribuir.map((turmaId) =>
        updTurmaAsync(turmaId, { instrutorId: atribInstId })
          .then((turma) => resultadoDaAtualizacao(turma, turmaId, 'atribuída'))
          // Rejeições de `confirmar` (pendente/rejeição) viram resultado
          // classificável — sem isso `Promise.all` rejeitaria e o loop de
          // classificação/reconciliação nunca executaria.
          .catch((erro): ResultadoAtrib => ({ ok: false, id: turmaId, tipo: 'atribuída', erro })),
      ),
      ...transferir.map(([turmaId]) =>
        updTurmaAsync(turmaId, { instrutorId: atribInstId })
          .then((turma) => resultadoDaAtualizacao(turma, turmaId, 'transferida'))
          .catch((erro): ResultadoAtrib => ({ ok: false, id: turmaId, tipo: 'transferida', erro })),
      ),
      // `instrutorId` nulo é aceito por `Atualizar<Turma>` e pelo backend
      // (`SincService` usa `longOuNull`; `TurmaService.validar` só valida
      // instrutor quando não nulo).
      ...remover.map((turmaId) =>
        updTurmaAsync(turmaId, { instrutorId: null })
          .then((turma) => resultadoDaAtualizacao(turma, turmaId, 'removida'))
          .catch((erro): ResultadoAtrib => ({ ok: false, id: turmaId, tipo: 'removida', erro })),
      ),
    ];

    const resultados = await Promise.all(ops);
    const { concluidas, falhas, pendentes, rejeitadas, locais, idsRejeitados } =
      classificarResultadosAtrib(resultados);

    // Atualiza o conjunto de operações pendentes de sincronização: só
    // pendências reais entram; sucesso e rejeição confirmada saem; falha
    // local não criou operação — mantém o estado atual.
    for (const r of resultados) {
      if (r.ok) {
        atribPendentes.delete(r.id);
      } else if (r.erro instanceof SincronizacaoPendenteError) {
        atribPendentes.add(r.id);
      } else if (r.erro instanceof ErroApi) {
        atribPendentes.delete(r.id); // rejeição definitiva: reconciliada a seguir
      }
    }

    // Reconcilia com o servidor apenas rejeições definitivas (4xx)
    // identificadas como `ErroApi`, buscando o estado confirmado via
    // `GET /api/dados` (autenticado e com escopo da unidade do usuário).
    // Operações pendentes (rede/5xx) preservam o cache otimista e a fila;
    // falhas locais não têm o que reconciliar.
    let reconciliadas = 0;
    let reconciliacaoFalhou = false;
    for (const id of idsRejeitados) {
      try {
        const banco = await buscarDados();
        const remota = banco.turmas?.find((t) => Number(t.id) === id);
        const idx = atribTurmas.findIndex((t) => Number(t.id) === id);
        if (idx >= 0 && remota) {
          atribTurmas[idx] = { ...atribTurmas[idx], instrutorId: remota.instrutorId ?? null };
          const cacheIdx = CACHE.turmas.findIndex((t) => Number(t.id) === id);
          if (cacheIdx >= 0) {
            CACHE.turmas[cacheIdx] = { ...CACHE.turmas[cacheIdx], instrutorId: remota.instrutorId ?? null };
          }
          salvarPrivado('turmas', CACHE.turmas);
          reconciliadas++;
        } else {
          reconciliacaoFalhou = true;
        }
      } catch {
        reconciliacaoFalhou = true;
      }
    }

    // Reconcilia a seleção com o cache real (não reenvia o que já foi aceito).
    atribTurmas = getTurmas()
      .filter((t) => t.unidadeId === uid())
      .sort((a, b) => String(a.nome).localeCompare(String(b.nome)));
    atribSel = new Set(
      atribTurmas
        .filter((t) => t.instrutorId === atribInstId && calcStatus(t) !== 'encerrada')
        .map((t) => Number(t.id)),
    );
    renderAtrib();
    atualizarResumoAtrib();

    if (falhas.length) {
      const detalhes: string[] = [];
      if (pendentes) detalhes.push(`${pendentes} pendente(s) de sincronização`);
      if (rejeitadas) detalhes.push(`${rejeitadas} recusada(s) pelo servidor`);
      if (locais) detalhes.push(`${locais} falha(s) local(is)`);
      const detalhe = detalhes.join(', ');
      const reconcInfo = idsRejeitados.length
        ? reconciliacaoFalhou
          ? ' (não foi possível confirmar o estado no servidor)'
          : ` (${reconciliadas} reconciliada(s) com o servidor)`
        : '';
      const filaInfo = pendentes ? ' As operações pendentes permanecem na fila.' : '';
      toast(
        `Atribuição parcial: ${concluidas} concluída(s), ${falhas.length} falharam (${detalhe})${reconcInfo}.${filaInfo}`,
        'aviso',
      );
      // Mantém o modal aberto para intervenção.
      return;
    }

    const partes: string[] = [];
    if (atribuir.length) partes.push(atribuir.length === 1 ? '1 atribuída' : `${atribuir.length} atribuídas`);
    if (transferir.length) partes.push(transferir.length === 1 ? '1 transferida' : `${transferir.length} transferidas`);
    if (remover.length) partes.push(remover.length === 1 ? '1 removida' : `${remover.length} removidas`);
    toast('Atribuição atualizada: ' + partes.join(', ') + '.', 'ok');
    modalFechar('modalAtrib');
    rdInstrutores();
    rdTurmas();
  } catch (erro) {
    toast('Atribuição mantida localmente, aguardando sincronização.', 'aviso');
  } finally {
    atribSalvando = false;
    bloquearControlesAtrib(false);
    atualizarResumoAtrib();
  }
}

// ---------------------------------------------------------------------------
// Mapa de salas
// ---------------------------------------------------------------------------

interface PeriodoMapa {
  turno: string;
  turmaNome: string;
  instNome: string | null;
  stat: 'ocupada' | 'iminente';
  hora?: string;
}

interface InfoSala {
  stat: StatusSala;
  periodos: PeriodoMapa[];
  turnosOcupados: string[];
  turnoAtivo: string;
  turmaNome: string;
  instNome: string;
  override: OverrideSala | null;
}

let mapaStatusFiltro: MapaStatus = '';

export function mapaChipStatus(btn: HTMLElement): void {
  const status = btn.getAttribute('data-arg');
  mapaStatusFiltro = ['livre', 'ocupada', 'iminente', 'manutencao', 'indisponivel'].includes(status ?? '')
    ? (status as MapaStatus)
    : '';
  rdMapa();
}

export function mapaLimparFiltros(): void {
  ['mapaBusca', 'mapaFiltBloco', 'mapaFiltAndar', 'mapaFiltTurno'].forEach((id) => {
    const el = tryById<HTMLInputElement | HTMLSelectElement>(id);
    if (el) el.value = '';
  });
  mapaStatusFiltro = '';
  rdMapa();
}

/** Adapta o cálculo comum aos metadados usados pelo card do coordenador. */
function calcSalaStatus(s: ReturnType<typeof getSalaById>, hj: string, turnoFiltro: string, remoto?: SalaStatusRemoto): InfoSala {
  if (!s) {
    return { stat: 'livre', periodos: [], turnosOcupados: [], turnoAtivo: '', turmaNome: '', instNome: '', override: null };
  }
  // Override manual local tem precedência sobre o status remoto (mesma regra
  // de calcularStatusSala) — ver mesclarStatusRemoto.
  const info = mesclarStatusRemoto(calcularStatusSala(s, hj, turnoFiltro), remoto, turnoFiltro);
  const turnosOcupados = info.override
    ? info.stat === 'livre' ? [] : ['Manual']
    : info.periodos.map((periodo) => periodo.turno).filter((turno, i, list) => list.indexOf(turno) === i);
  return {
    ...info,
    turnosOcupados,
    turnoAtivo: info.periodos[0]?.turno ?? '',
    turmaNome: info.periodos[0]?.turmaNome ?? '',
    instNome: info.periodos[0]?.instNome ?? '',
  };
}

const ICONE_STATUS: Record<string, string> = Object.fromEntries(
  Object.entries(STATUS_UI).map(([status, ui]) => [
    status,
    `<span class="ic-dot ic-${ui.classe}"></span>`,
  ]),
);

/** Card visual de uma sala no mapa, com a barra de override manual. */
function buildSalaCard(s: NonNullable<ReturnType<typeof getSalaById>>, info: InfoSala): string {
  const statusIcon = ICONE_STATUS[info.stat] ?? ICONE_STATUS.livre;
  const turnos = (s.turnos ?? s.turnosDisponiveis ?? []) as Turno[];
  const statusLabel = labelSalaStatus(info.stat);
  const bloqueada = info.stat === 'manutencao' || info.stat === 'indisponivel';
  const ocupacaoPercent = bloqueada
    ? 100
    : turnos.length
      ? Math.min(100, Math.round((info.periodos.length / turnos.length) * 100))
      : info.stat === 'livre' ? 0 : 100;

  const turnosHtml = turnos
    .map((t) => {
      const per = info.periodos ? info.periodos.find((p) => p.turno === t) : null;
      const cls = 'mapa-turno' + (per ? (per.stat === 'ocupada' ? ' ocupado' : ' iminente-turno') : '');
      return (
        '<span class="' +
        cls +
        '" title="' +
        (per ? esc(per.turmaNome) : 'Livre') +
        '">' +
        String(t).charAt(0) +
        '</span>'
      );
    })
    .join('');

  let ocupHtml = '';
  if (info.periodos && info.periodos.length) {
    ocupHtml = '<div class="sc-ocupacao">';
    if (info.override) {
      ocupHtml +=
        '<div class="sc-periodo sc-override">' +
        '<span class="sc-periodo-turno ' +
        (info.stat === 'ocupada' ? 'ocp' : 'imi') +
        '"><i class="ph ph-gear"></i> Manual</span>' +
        '<div class="sc-turma">' +
        esc(info.override.motivo || 'Status manual') +
        '</div>' +
        '<div class="sc-inst">por ' +
        esc(info.override.por) +
        '</div>' +
        '</div>';
    } else {
      info.periodos.forEach((per) => {
        const ic =
          per.stat === 'ocupada'
            ? '<span class="ic-dot ic-ocupada"></span>'
            : '<span class="ic-dot ic-iminente"></span>';
        ocupHtml +=
          '<div class="sc-periodo">' +
          '<span class="sc-periodo-turno ' +
          (per.stat === 'ocupada' ? 'ocp' : 'imi') +
          '">' +
          ic +
          ' ' +
          esc(per.turno) +
          '</span>' +
          '<div class="sc-turma">' +
          (per.turmaNome && per.turmaNome !== 'Sem turma'
            ? '<i class="ph ph-books"></i> ' + esc(per.turmaNome)
            : '<span class="bdg bdg-amber" style="font-size:.65rem">Sem turma</span>') +
          '</div>' +
          (per.instNome
            ? '<div class="sc-inst"><i class="ph ph-user"></i> ' + esc(per.instNome) + '</div>'
            : '') +
          (per.hora ? '<div class="sc-inst"><i class="ph ph-clock"></i> ' + esc(per.hora) + '</div>' : '') +
          '</div>';
      });
    }
    ocupHtml += '</div>';
  } else if (info.override) {
    ocupHtml =
      '<div class="sc-ocupacao sc-override">' +
      '<div class="sc-periodo"><span class="sc-periodo-turno">' +
      statusIcon + ' ' + statusLabel +
      '</span><div class="sc-turma">' +
      esc(info.override.motivo || 'Status manual') +
      '</div><div class="sc-inst">por ' + esc(info.override.por) + '</div></div></div>';
  } else {
    ocupHtml = `<div class="sc-livre-label">${statusIcon} Disponível</div>`;
  }

  const sid = s.id;
  const ovU = s.unidadeId || uid();
  const ovOcup = info.stat === 'ocupada' ? 'ov-active' : '';
  const ovIminn = info.stat === 'iminente' ? 'ov-active' : '';
  const ovManutencao = info.stat === 'manutencao' ? 'ov-active' : '';
  const ovIndisponivel = info.stat === 'indisponivel' ? 'ov-active' : '';
  const ovLivre = info.stat === 'livre' && !info.override ? 'ov-active' : '';
  const ovBtn =
    '<div class="sc-override-bar">' +
    '<button class="sc-ov-btn ' +
    ovOcup +
    '"  data-sid="' +
    sid +
    '" data-uid="' +
    ovU +
    '" data-st="ocupada"   data-action="ovClick" title="Marcar como Ocupada"><span class="ic-dot ic-ocupada"></span></button>' +
    '<button class="sc-ov-btn ' +
    ovIminn +
    '" data-sid="' +
     sid +
     '" data-uid="' +
     ovU +
     '" data-st="iminente" data-action="ovClick" title="Marcar como Em Breve"><span class="ic-dot ic-iminente"></span></button>' +
    '<button class="sc-ov-btn ' +
    ovManutencao +
    '" data-sid="' +
    sid +
    '" data-uid="' +
    ovU +
    '" data-st="manutencao" data-action="ovClick" title="Marcar como Em manutenção"><span class="ic-dot ic-manutencao"></span></button>' +
    '<button class="sc-ov-btn ' +
    ovIndisponivel +
    '" data-sid="' +
    sid +
    '" data-uid="' +
    ovU +
    '" data-st="indisponivel" data-action="ovClick" title="Marcar como Indisponível"><span class="ic-dot ic-indisponivel"></span></button>' +
    '<button class="sc-ov-btn ' +
    ovLivre +
    '" data-sid="' +
    sid +
    '" data-uid="' +
    ovU +
    '" data-st="livre"     data-action="ovClick" title="Marcar como Livre"><span class="ic-dot ic-livre"></span></button>' +
    (info.override
      ? '<button class="sc-ov-btn sc-ov-auto" data-sid="' +
        sid +
        '" data-uid="' +
        ovU +
        '" data-st="auto" data-action="ovClick" title="Voltar ao automático"><i class="ph ph-arrows-clockwise"></i> Auto</button>'
      : '') +
    '</div>';

  return (
    '<div class="sala-card-v2 ' +
    info.stat +
    (info.override ? ' has-override' : '') +
    '">' +
    '<div class="sc-header">' +
    '<div class="sc-nome">' +
    esc(s.nome) +
    (info.override ? '<span class="sc-ov-tag"><i class="ph ph-gear"></i></span>' : '') +
    '</div>' +
    '<div class="sc-status-dot ' +
    info.stat +
    '"></div>' +
    '</div>' +
    '<div class="sc-tipo">' +
    esc(s.tipo) +
    '</div>' +
    '<div class="sc-status-label ' + info.stat + '"><span class="sc-status-dot ' + info.stat + '"></span>' + statusLabel + '</div>' +
    '<div class="sc-ocupacao-bar" role="progressbar" aria-valuenow="' + ocupacaoPercent + '" aria-valuemin="0" aria-valuemax="100" aria-label="Ocupação da sala: ' + ocupacaoPercent + '%"><span style="width:' + ocupacaoPercent + '%"></span></div>' +
    '<div class="sc-meta">' +
    '<div class="sc-meta-item" title="Andar"><span class="sc-meta-icon"><i class="ph ph-buildings"></i></span>' +
    esc(s.andar || '—') +
    '</div>' +
    '<div class="sc-meta-item" title="Bloco"><span class="sc-meta-icon"><i class="ph ph-map-pin"></i></span>' +
    esc(s.bloco || '—') +
    '</div>' +
    '<div class="sc-meta-item" title="Capacidade"><span class="sc-meta-icon"><i class="ph ph-users"></i></span>' +
    s.capacidade +
    ' pess.</div>' +
    '</div>' +
    '<div class="sc-turnos">' +
    turnosHtml +
    '</div>' +
    ocupHtml +
    ovBtn +
    '</div>'
  );
}

/** Handler dos botoes de override manual do mapa. */
export function ovClick(btn: HTMLElement): void {
  const salaId = parseInt(btn.getAttribute('data-sid') || '', 10);
  const unidadeId = parseInt(btn.getAttribute('data-uid') || '', 10);
  const bruto = btn.getAttribute('data-st') || '';

  if (!Number.isFinite(salaId) || !Number.isFinite(unidadeId)) return;
  if (bruto === 'auto') {
    aplicarOverride(salaId, unidadeId, null, '', btn);
    return;
  }

  const status = bruto as StatusManualSala;
  if (status === 'livre') {
    aplicarOverride(salaId, unidadeId, status, '', btn);
  } else if (STATUS_COM_MOTIVO.includes(status)) {
    abrirModalMotivoSala(salaId, unidadeId, status, btn);
  }
}

function initModalMotivoSala(): void {
  const overlay = tryById<HTMLDivElement>('modal-motivo-sala');
  const motivo = tryById<HTMLTextAreaElement>('motivo');
  if (!overlay || !motivo || overlay.dataset.inicializado === 'true') return;

  overlay.dataset.inicializado = 'true';
  motivo.addEventListener('input', () => {
    if (!modalMotivoSalaState?.salvando) setModalErroSala('');
    atualizarModalMotivoSala();
  });
  overlay.addEventListener('click', (evento) => {
    if (evento.target === overlay) fecharModalMotivoSala();
  });
  document.addEventListener('keydown', (evento) => {
    if (evento.key === 'Escape' && modalMotivoSalaState && !modalMotivoSalaState.salvando) {
      fecharModalMotivoSala();
    }
  });
}

function abrirModalMotivoSala(
  salaId: number,
  unidadeId: number,
  status: StatusManualSala,
  acionador: HTMLElement,
): void {
  const sala = getSalaById(salaId);
  const overlay = tryById<HTMLDivElement>('modal-motivo-sala');
  const motivo = tryById<HTMLTextAreaElement>('motivo');
  if (!sala || !overlay || !motivo) return;

  const conflitos = getReservas().filter(
    (reserva) =>
      reserva.salaId === salaId && reserva.unidadeId === unidadeId && reserva.status === 'ATIVA',
  ).length;

  modalMotivoSalaState = { salaId, unidadeId, status, acionador, salvando: false, pendente: false };
  const titulo = tryById('titulo-motivo-sala');
  const novoEstado = tryById('novo-estado-motivo-sala');
  const aviso = tryById<HTMLDivElement>('aviso-reservas-motivo-sala');
  if (titulo) titulo.textContent = `Alteração manual — ${sala.nome}`;
  if (novoEstado) novoEstado.textContent = labelSalaStatus(status);
  if (aviso) {
    aviso.hidden = !(status === 'manutencao' || status === 'indisponivel') || conflitos === 0;
    aviso.innerHTML = aviso.hidden
      ? ''
      : `<strong>${conflitos} reserva(s) ativa(s) encontrada(s).</strong> As reservas existentes serão preservadas. O bloqueio impedirá novas reservas nesta sala.`;
  }
  motivo.value = '';
  setModalErroSala('');
  modalAbrir('modal-motivo-sala');
  overlay.setAttribute('aria-hidden', 'false');
  overlay.setAttribute('aria-busy', 'false');
  atualizarModalMotivoSala();
  requestAnimationFrame(() => motivo.focus());
}

function atualizarModalMotivoSala(): void {
  const motivo = tryById<HTMLTextAreaElement>('motivo');
  const contador = tryById('contador-motivo-sala');
  const confirmar = tryById<HTMLButtonElement>('confirmar-motivo-sala');
  if (!motivo || !confirmar) return;
  const tamanho = motivo.value.length;
  if (contador) contador.textContent = `${tamanho}/${MOTIVO_MAX}`;
  confirmar.disabled = Boolean(modalMotivoSalaState?.salvando || modalMotivoSalaState?.pendente)
    || !motivo.value.trim() || tamanho > MOTIVO_MAX;
}

function sugerirMotivoSala(motivoSugerido: string): void {
  const campo = tryById<HTMLTextAreaElement>('motivo');
  if (!campo || modalMotivoSalaState?.salvando) return;
  campo.value = motivoSugerido.slice(0, MOTIVO_MAX);
  campo.focus();
  atualizarModalMotivoSala();
}

function setModalErroSala(mensagem: string): void {
  const erro = tryById<HTMLDivElement>('erro-motivo-sala');
  if (!erro) return;
  erro.textContent = mensagem;
  erro.style.display = mensagem ? 'block' : 'none';
  erro.className = mensagem ? 'fmsg erro' : 'fmsg';
}

function setModalSalvando(salvando: boolean): void {
  const overlay = tryById<HTMLDivElement>('modal-motivo-sala');
  const confirmar = tryById<HTMLButtonElement>('confirmar-motivo-sala');
  const motivo = tryById<HTMLTextAreaElement>('motivo');
  const carregando = document.querySelector<HTMLElement>('[data-testid="carregando-motivo-sala"]');
  const label = document.querySelector<HTMLElement>('.modal-motivo-confirmar-label');
  const cancelar = tryById<HTMLButtonElement>('cancelar-motivo-sala');
  const fechar = tryById<HTMLButtonElement>('fechar-motivo-sala');
  if (!overlay || !confirmar || !motivo || !carregando || !label || !cancelar || !fechar) return;

  overlay.setAttribute('aria-busy', String(salvando));
  motivo.disabled = salvando;
  confirmar.disabled = salvando;
  cancelar.disabled = salvando;
  fechar.disabled = salvando;
  overlay.querySelectorAll<HTMLButtonElement>('.modal-motivo-sugestao').forEach((chip) => {
    chip.disabled = salvando;
  });
  carregando.hidden = !salvando;
  label.hidden = salvando;
}

function fecharModalMotivoSala(forcar = false): void {
  if (modalMotivoSalaState?.salvando && !forcar) return;
  const acionador = modalMotivoSalaState?.acionador;
  const overlay = tryById<HTMLDivElement>('modal-motivo-sala');
  modalFechar('modal-motivo-sala');
  overlay?.setAttribute('aria-hidden', 'true');
  overlay?.setAttribute('aria-busy', 'false');
  modalMotivoSalaState = null;
  requestAnimationFrame(() => {
    if (acionador?.isConnected) acionador.focus();
  });
}

export function cancelarMotivoSala(): void {
  fecharModalMotivoSala();
}

export function sugerirMotivoSalaAcao(motivoSugerido: string): void {
  sugerirMotivoSala(motivoSugerido);
}

function mensagemErroOverride(erro: unknown): string {
  if (erro instanceof ErroApi && [400, 403, 404, 409, 422].includes(erro.status)) {
    return `Alteração recusada pelo servidor (${erro.status}): ${erro.message}`;
  }
  if (erro instanceof SincronizacaoPendenteError) {
    return 'Alteração mantida localmente e aguardando sincronização.';
  }
  return 'Não foi possível concluir a alteração. Tente novamente.';
}

export async function confirmarMotivoSala(): Promise<void> {
  const state = modalMotivoSalaState;
  const motivoCampo = tryById<HTMLTextAreaElement>('motivo');
  if (!state || state.salvando || state.pendente || !motivoCampo) return;

  const motivo = motivoCampo.value.trim();
  if (!motivo || motivoCampo.value.length > MOTIVO_MAX) {
    setModalErroSala('Informe um motivo com até 120 caracteres.');
    atualizarModalMotivoSala();
    return;
  }

  state.salvando = true;
  setModalSalvando(true);
  const sessao = getSessao();
  try {
    await setOverrideAsync(state.salaId, state.unidadeId, state.status, motivo, sessao?.nome ?? '—');
    const salaId = state.salaId;
    const status = state.status;
    fecharModalMotivoSala(true);
    rdMapa();
    requestAnimationFrame(() => {
      const novoAcionador = document.querySelector<HTMLElement>(
        `button[data-sid="${salaId}"][data-st="${status}"]`,
      );
      novoAcionador?.focus();
    });
    toast('Estado manual da sala atualizado.', 'ok');
  } catch (erro: unknown) {
    state.salvando = false;
    state.pendente = erro instanceof SincronizacaoPendenteError;
    setModalSalvando(false);
    setModalErroSala(mensagemErroOverride(erro));
    rdMapa();
    atualizarModalMotivoSala();
  }
}

function aplicarOverride(
  salaId: number,
  unidadeId: number,
  status: StatusManualSala | null,
  motivo: string,
  acionador: HTMLElement,
): void {
  const sessao = getSessao();
  void setOverrideAsync(salaId, unidadeId, status, motivo, sessao?.nome ?? '—')
    .then(() => {
      rdMapa();
      requestAnimationFrame(() => {
        const novoAcionador = document.querySelector<HTMLElement>(
          `button[data-sid="${salaId}"][data-st="${status ?? 'auto'}"]`,
        );
        (novoAcionador ?? acionador).focus();
      });
    })
    .catch((erro: unknown) => {
      const mensagem = mensagemErroOverride(erro);
      rdMapa();
      toast(mensagem, erro instanceof SincronizacaoPendenteError ? 'aviso' : 'erro');
    });
}

/**
 * Detecta conflito de reserva reaproveitando a regra unica do dashboard.
 *
 * Correcao: no legado esta funcao delegava para `verificarConflito`, definida
 * em `reservas.js`, arquivo que **nao** era carregado por `coordenador.html`.
 * O `typeof verificarConflito === 'function'` era portanto sempre falso e a
 * verificacao de conflito estava silenciosamente desativada nesta pagina.
 */
function checarConflito(
  salaId: number,
  turno: string,
  dias: DiaSemana[],
  dataInicio: string,
  dataFim: string,
  ignorarId: number | null,
): string | null {
  const nova: ReservaCandidata = { salaId, turno, diasSemana: dias, dataInicio, dataFim };
  return verificarConflito(nova, ignorarId || null);
}

/** Renderiza os cards do mapa de salas agrupados por bloco e andar. */
export async function rdMapa(): Promise<void> {
  const salas = getSalasByUnidade(uid() as number);
  const cont = tryById('mapaSalas');
  if (cont === null) return;
  if (!salas.length) {
    cont.innerHTML =
      '<p class="txt2">Nenhuma sala cadastrada. Vá em Salas para cadastrar.</p>';
    return;
  }
  const hj = hojeISO();

  const filtTurno = tryById<HTMLSelectElement>('mapaFiltTurno')?.value ?? '';
  const filtBloco = tryById<HTMLSelectElement>('mapaFiltBloco')?.value ?? '';
  const filtAndar = tryById<HTMLSelectElement>('mapaFiltAndar')?.value ?? '';
  const buscaNome =
    tryById<HTMLInputElement>('mapaBusca')?.value.toLowerCase().trim() ?? '';

  const salasBase = salas.filter((s) => {
    if (
      buscaNome &&
      !String(s.nome).toLowerCase().includes(buscaNome) &&
      !String(s.tipo).toLowerCase().includes(buscaNome)
    ) {
      return false;
    }
    if (filtBloco && (s.bloco || '') !== filtBloco) return false;
    if (filtAndar && (s.andar || '') !== filtAndar) return false;
    if (filtTurno && !(s.turnos ?? s.turnosDisponiveis ?? []).includes(filtTurno as Turno)) {
      return false;
    }
    return true;
  });

  let statusRemoto = new Map<number, SalaStatusRemoto>();
  try {
    const estados = await buscarStatusSalas({ unidadeId: uid() ?? undefined, inicio: hj, fim: hj });
    statusRemoto = new Map(estados.map((estado) => [estado.id, estado]));
  } catch {
    // O cache local continua sendo usado quando a API estiver temporariamente offline.
  }
  const infoMap: Record<number, InfoSala> = {};
  salasBase.forEach((s) => {
    infoMap[s.id] = calcSalaStatus(s, hj, filtTurno, statusRemoto.get(s.id));
  });
  const contadores = {
    livre: salasBase.filter((s) => infoMap[s.id].stat === 'livre').length,
    ocupada: salasBase.filter((s) => infoMap[s.id].stat === 'ocupada').length,
    iminente: salasBase.filter((s) => infoMap[s.id].stat === 'iminente').length,
    manutencao: salasBase.filter((s) => infoMap[s.id].stat === 'manutencao').length,
    indisponivel: salasBase.filter((s) => infoMap[s.id].stat === 'indisponivel').length,
  };
  const chipsEl = tryById('mapaStatusChips');
  if (chipsEl) chipsEl.innerHTML = renderMapaChips(contadores, mapaStatusFiltro);
  const salasFiltradas = mapaStatusFiltro
    ? salasBase.filter((s) => infoMap[s.id].stat === mapaStatusFiltro)
    : salasBase;
  const total = salasFiltradas.length;
  const legEl = tryById('mapaLegenda');
  if (legEl !== null) {
    legEl.innerHTML =
      `<span class="leg-item livre"><span class="ic-dot ic-livre"></span> Livre: ${contadores.livre}</span>` +
      `<span class="leg-item ocupada"><span class="ic-dot ic-ocupada"></span> Ocupada: ${contadores.ocupada}</span>` +
      `<span class="leg-item iminente"><span class="ic-dot ic-iminente"></span> Em breve: ${contadores.iminente}</span>` +
      `<span class="leg-item manutencao"><span class="ic-dot ic-manutencao"></span> Em manutenção: ${contadores.manutencao}</span>` +
      `<span class="leg-item indisponivel"><span class="ic-dot ic-indisponivel"></span> Indisponível: ${contadores.indisponivel}</span>` +
      `<span class="leg-total">Total: ${total} sala(s)</span>`;
  }

  if (!salasFiltradas.length) {
    cont.innerHTML =
      '<p class="txt2" style="padding:24px">Nenhuma sala encontrada com esses filtros.</p>';
    rdMapaFuturas();
    return;
  }

  const grupos: Record<string, Record<string, typeof salas>> = {};
  salasFiltradas.forEach((s) => {
    const bloco = s.bloco || 'Sem Bloco';
    const andar = s.andar || 'Sem Andar';
    if (!grupos[bloco]) grupos[bloco] = {};
    if (!grupos[bloco][andar]) grupos[bloco][andar] = [];
    grupos[bloco][andar].push(s);
  });

  const html: string[] = [];
  Object.keys(grupos)
    .sort()
    .forEach((bloco) => {
      html.push('<div class="mapa-bloco">');
      html.push(
        '<div class="mapa-bloco-titulo"><i class="ph ph-map-pin"></i> ' + esc(bloco) + '</div>',
      );
      Object.keys(grupos[bloco])
        .sort()
        .forEach((andar) => {
          html.push('<div class="mapa-andar">');
          html.push(
            '<div class="mapa-andar-titulo"><i class="ph ph-buildings"></i> ' +
              esc(andar) +
              '</div>',
          );
          html.push('<div class="mapa-andar-grid">');
          grupos[bloco][andar].forEach((s) => {
            html.push(buildSalaCard(s, infoMap[s.id]));
          });
          html.push('</div></div>');
        });
      html.push('</div>');
    });

  cont.innerHTML = html.join('');
  rdMapaFuturas();
}

/** Tabela de reservas futuras (14 dias) + solicitacoes aprovadas. */
function rdMapaFuturas(): void {
  const tb = tryById('tbFuturasCoord');
  if (tb === null) return;
  const hj = hojeISO();
  const hoje14 = new Date();
  hoje14.setDate(hoje14.getDate() + 14);
  const fim14 = hoje14.toISOString().split('T')[0];

  const fut = getReservas()
    .filter((r) => r.unidadeId === uid() && String(r.dataFim) >= hj && String(r.dataInicio) <= fim14)
    .sort((a, b) => String(a.dataInicio).localeCompare(String(b.dataInicio)))
    .slice(0, 20);
  const sAprov = getSolics().filter(
    (s) =>
      s.unidadeId === uid() && s.status === 'aprovada' && String(s.data) >= hj && String(s.data) <= fim14,
  );

  if (!fut.length && !sAprov.length) {
    tb.innerHTML =
      '<tr class="empty-row"><td colspan="5">Sem reservas nos próximos 14 dias.</td></tr>';
    return;
  }

  const rows: string[] = fut.map((r) => {
    const sala = getSalaById(r.salaId);
    const t = getTurmaById(r.turmaId);
    const inst = t && t.instrutorId ? getUserById(t.instrutorId) : null;
    const horario =
      r.horaInicio && r.horaFim
        ? '<div style="font-size:.72rem;color:var(--text3)"><i class="ph ph-clock"></i> ' +
          r.horaInicio +
          ' - ' +
          r.horaFim +
          '</div>'
        : '';
    return (
      '<tr><td><strong>' +
      esc(sala ? sala.nome : '—') +
      '</strong>' +
      (sala && sala.bloco
        ? '<div style="font-size:.75rem;color:var(--text3)">' +
          esc(sala.bloco) +
          ' · ' +
          esc(sala.andar || '') +
          '</div>'
        : '') +
      '</td><td class="mono">' +
      esc(t ? t.nome : '—') +
      '</td>' +
      '<td>' +
      esc(inst ? inst.nome : '—') +
      '</td>' +
      '<td style="font-size:.82rem">' +
      fmtData(r.dataInicio) +
      ' → ' +
      fmtData(r.dataFim) +
      horario +
      '</td>' +
      '<td style="font-size:.82rem">' +
      (r.diasSemana ?? []).map((d) => d.toUpperCase()).join(', ') +
      ' · ' +
      esc(r.turno) +
      '</td></tr>'
    );
  });

  sAprov.forEach((s) => {
    const sala = getSalaById(s.salaId);
    const inst = getUserById(s.instrutorId);
    const base = Array.isArray(s.turnos) && s.turnos.length
      ? s.turnos
      : s.turno
        ? [s.turno]
        : [];
    const turnos = [...new Set(base as string[])].join(', ') || '—';
    rows.push(
      '<tr style="background:var(--green-l)"><td><strong>' +
        esc(sala ? sala.nome : '—') +
        '</strong>' +
        (sala && sala.bloco
          ? '<div style="font-size:.75rem;color:var(--text3)">' +
            esc(sala.bloco) +
            ' · ' +
            esc(sala.andar || '') +
            '</div>'
          : '') +
        '</td><td class="mono"><span class="bdg bdg-green">Solicitação</span></td>' +
        '<td>' +
        esc(inst ? inst.nome : '—') +
        '</td>' +
        '<td style="font-size:.82rem">' +
        fmtData(s.data) +
        '</td>' +
        '<td style="font-size:.82rem">' +
        esc(turnos) +
        '</td></tr>',
    );
  });

  tb.innerHTML = rows.join('');
}

/** Recarrega os filtros de bloco/andar do mapa. */
function popularFiltrosMapa(): void {
  const salas = getSalasByUnidade(uid() as number);
  const blocos = [...new Set(salas.map((s) => s.bloco || '').filter(Boolean))].sort();
  const andares = [...new Set(salas.map((s) => s.andar || '').filter(Boolean))].sort();

  const selB = tryById<HTMLSelectElement>('mapaFiltBloco');
  if (selB !== null) {
    const curB = selB.value;
    selB.innerHTML =
      '<option value="">Todos os blocos</option>' +
      blocos
        .map((b) => `<option${b === curB ? ' selected' : ''}>${esc(b)}</option>`)
        .join('');
  }
  const selA = tryById<HTMLSelectElement>('mapaFiltAndar');
  if (selA !== null) {
    const curA = selA.value;
    selA.innerHTML =
      '<option value="">Todos os andares</option>' +
      andares
        .map((a) => `<option${a === curA ? ' selected' : ''}>${esc(a)}</option>`)
        .join('');
  }
}

// ---------------------------------------------------------------------------
// Solicitacoes
// ---------------------------------------------------------------------------

/** Lista as solicitacoes da unidade (pendentes primeiro). */
export function rdSolics(): void {
  const todos = getSolics()
    .filter((s) => s.unidadeId === uid())
    .slice()
    .sort((a, b) => {
      if (a.status === 'pendente' && b.status !== 'pendente') return -1;
      if (a.status !== 'pendente' && b.status === 'pendente') return 1;
      return String(b.criadaEm || '').localeCompare(String(a.criadaEm || ''));
    });

  const cont = byId('listaSolics');
  const pendentes = todos.filter((s) => s.status === 'pendente');
  const aprovadas = todos.filter((s) => s.status === 'aprovada');
  const recusadas = todos.filter((s) => s.status === 'recusada');
  const canceladas = todos.filter((s) => s.status === 'cancelada');
  const expiradas = todos.filter((s) => s.status === 'expirada');
  setText('solicCountPendentes', pendentes.length);
  setText('solicCountAprovadas', aprovadas.length);
  setText('solicCountRecusadas', recusadas.length);
  setText('solicCountCanceladas', canceladas.length);
  setText('solicCountExpiradas', expiradas.length);
  document.querySelectorAll<HTMLElement>('[data-solic-tab]').forEach((tab) => {
    tab.classList.toggle('ativo', tab.dataset['solicTab'] === (window as Window & { _solicTab?: string })._solicTab);
  });
  const aba = (window as Window & { _solicTab?: string })._solicTab ?? 'pendente';
  const list = todos.filter((s) => s.status === aba);

  // Estado de carregamento inicial: exibe mensagem clara enquanto a primeira
  // sincronização não concluiu. Evita "Nenhuma solicitação recebida" prematuro.
  // (Não renderiza do cache durante o carregamento — cache-first fica para etapa futura.)
  if (solicitacoesCarregando) {
    cont.innerHTML = '<p class="txt2">Carregando solicitações...</p>';
    return;
  }

  // Estado de erro: última sincronização falhou e não há dados para exibir.
  // O erro é limpo no início de cada nova tentativa de sincronização
  // (sincronizarServidor), não na renderização.
  if (ultimaSincronizacaoFalhou() && todos.length === 0) {
    cont.innerHTML = '<p class="txt2" style="color:var(--red)">Não foi possível carregar as solicitações. Tentando novamente...</p>';
    return;
  }

  const fingerprint =
    `${aba}|${list.map((s) => `${s.id}:${s.status}:${s.respondidaEm || ''}:${s.motivo || ''}`).join(',')}|` +
    `recusa:${recusaSolicId}:${recusaSalvando}:${recusaErro || ''}|` +
    `cancel:${cancelamentoSolicId}:${cancelamentoSalvando}:${cancelamentoErro || ''}`;

  // Preserva o estado de edição (textarea de recusa/cancelamento) para que uma
  // atualização automática com dados inalterados não apague o texto digitado,
  // o foco nem o scroll. Capturado antes de qualquer reconstrução.
  const textareaIds = ['motivoRecusaSolic', 'motivoCancelamentoSolic'];
  const valoresTextareas = new Map<string, string>();
  textareaIds.forEach((id) => {
    const el = document.getElementById(id) as HTMLTextAreaElement | null;
    if (el) valoresTextareas.set(id, el.value);
  });
  const textareaAtiva = document.activeElement as HTMLTextAreaElement | null;
  const idTextareaAtiva =
    textareaAtiva && textareaAtiva.id ? textareaAtiva.id : null;
  const inicioSelecao = textareaAtiva ? textareaAtiva.selectionStart : null;
  const fimSelecao = textareaAtiva ? textareaAtiva.selectionEnd : null;
  const scrollAntes = cont.scrollTop;

  const ultimaImpressao = (window as Window & { _rdSolicsImpressao?: string })._rdSolicsImpressao;
  if (ultimaImpressao === fingerprint) {
    // Dados e estado da seção não mudaram: evita rebuild, flash e perda de foco.
    return;
  }
  (window as Window & { _rdSolicsImpressao?: string })._rdSolicsImpressao = fingerprint;

  if (!list.length) {
    cont.innerHTML = '<p class="txt2">Nenhuma solicitação recebida.</p>';
    return;
  }
  cont.innerHTML = list.map((s) => cardSolic(s)).join('');

  valoresTextareas.forEach((valor, id) => {
    const novo = document.getElementById(id) as HTMLTextAreaElement | null;
    if (novo) novo.value = valor;
  });
  if (idTextareaAtiva) {
    const novo = document.getElementById(idTextareaAtiva) as HTMLTextAreaElement | null;
    if (novo) {
      if (inicioSelecao !== null && fimSelecao !== null) {
        try { novo.setSelectionRange(inicioSelecao, fimSelecao); } catch { /* ignore */ }
      }
      if (document.activeElement !== novo) {
        try { novo.focus(); } catch { /* ignore */ }
      }
    }
  }
  cont.scrollTop = scrollAntes;
}

export function selecionarAbaSolic(tab: string): void {
  (window as Window & { _solicTab?: string })._solicTab = tab;
  rdSolics();
}

interface DiagnosticoSolicitacao {
  rotulos: string[];
  impedimentos: string[];
}

/** Exportado para teste de regressão (homologação: solicitação 717). */
export function diagnosticarSolicitacao(s: Solicitacao): DiagnosticoSolicitacao {
  const rotulos: string[] = [];
  const impedimentos: string[] = [];
  const hoje = hojeTemporalISO();
  const inicio = String(s.dataInicio || s.data || '');
  const fim = String(s.dataFim || s.data || inicio);
  if (inicio < hoje || fim < hoje) {
    rotulos.push('Data passada');
    impedimentos.push('A data solicitada já passou.');
  }
  const turnos = (s.turnos?.length ? s.turnos : s.turno ? [s.turno] : []) as string[];
  const reservas = getReservas();
  const equivalente = getSolics().some((outra) =>
    outra.id !== s.id &&
    outra.status === 'pendente' &&
    outra.instrutorId === s.instrutorId &&
    outra.unidadeId === s.unidadeId &&
    outra.salaId === s.salaId &&
    (outra.turmaId ?? null) === (s.turmaId ?? null) &&
    String(outra.dataInicio || outra.data) === inicio &&
    String(outra.dataFim || outra.data) === fim &&
    JSON.stringify(outra.turnos ?? [outra.turno]) === JSON.stringify(s.turnos ?? [s.turno]) &&
    JSON.stringify(outra.diasSemana ?? []) === JSON.stringify(s.diasSemana ?? []),
  );
  if (equivalente) {
    rotulos.push('Duplicada');
    impedimentos.push('Já existe uma solicitação pendente equivalente.');
  }
  // Compatibilidade turma x turnos: mesma regra do backend
  // (SolicitacaoService.validarTurnosDaTurma), reaproveitando o helper do
  // módulo do instrutor. Sem os dados da turma não se presume compatibilidade:
  // a validação definitiva continua sendo a do backend.
  if (s.turmaId) {
    const turma = getTurmaById(s.turmaId);
    if (!turma) {
      rotulos.push('Turma indisponível');
      impedimentos.push('Não foi possível validar os turnos: dados da turma indisponíveis.');
    } else {
      const naoPermitidos = turnos.filter(
        (turno) => !turnosCompativeisComTurma([turno as Turno], [String(turma.turno ?? '')]).length,
      );
      if (naoPermitidos.length) {
        rotulos.push('Turno incompatível com a turma');
        impedimentos.push(
          `Turno incompatível com a turma — não permitido(s): ${naoPermitidos.join(', ')}. ` +
            `Turno da turma: ${turma.turno || 'não cadastrado'}.`,
        );
      }
    }
  }
  for (const turno of turnos) {
    const conflito = verificarConflito({
      salaId: s.salaId,
      turno,
      diasSemana: (s.diasSemana ?? []) as DiaSemana[],
      dataInicio: inicio,
      dataFim: fim,
      horaInicio: s.horaInicio,
      horaFim: s.horaFim,
    });
    if (conflito) {
      rotulos.push(`Conflito no ${turno}`);
      impedimentos.push(conflito);
    }
  }
  const sala = getSalaById(s.salaId);
  if (sala?.statusManual === 'manutencao') {
    rotulos.push('Sala em manutenção');
    impedimentos.push('A sala está em manutenção.');
  } else if (sala?.statusManual === 'indisponivel') {
    rotulos.push('Sala indisponível');
    impedimentos.push('A sala está indisponível.');
  }
  for (const turno of turnos) {
    const label = classificarTurno(inicio, turno, s.horaInicio, s.horaFim);
    if (label) {
      rotulos.push(label);
      impedimentos.push(label === 'Turno encerrado'
        ? 'O período solicitado já terminou.'
        : 'O turno solicitado já está em andamento.');
    }
  }
  return { rotulos: [...new Set(rotulos)], impedimentos: [...new Set(impedimentos)] };
}

/** Exportado para teste de regressão (homologação: solicitação 717). */
export function cardSolic(s: Solicitacao): string {
  const sala = getSalaById(s.salaId);
  const inst = getUserById(s.instrutorId);
  const turma = s.turmaId ? getTurmaById(s.turmaId) : null;
  const base = Array.isArray(s.turnos) && s.turnos.length
    ? s.turnos
    : s.turno
      ? [s.turno]
      : [];
  const turnosStr = [...new Set(base as string[])].join(', ') || '—';
  const isPendente = s.status === 'pendente';
  const diagnostico = diagnosticarSolicitacao(s);
  const statusBadge = isPendente
    ? '<span class="bdg" style="background:var(--amber-l);color:var(--amber);border:1px solid var(--amber-d)">PENDENTE</span>'
    : `<span class="bdg ${s.status === 'aprovada' ? 'bdg-green' : s.status === 'expirada' ? '' : 'bdg-red'}">${String(s.status).toUpperCase()}</span>`;

  let dataLabel: string;
  if (s.modo === 'periodo' || s.dataInicio !== s.dataFim) {
    dataLabel = fmtData(s.dataInicio || s.data) + ' → ' + fmtData(s.dataFim || s.data);
  } else if (s.datasEspecificas && s.datasEspecificas.length > 1) {
    dataLabel = `${s.datasEspecificas.length} data(s) específica(s)`;
  } else {
    dataLabel = fmtData(s.data || s.dataInicio);
  }

  const diasLabel =
    Array.isArray(s.diasSemana) && s.diasSemana.length
      ? s.diasSemana.map((d: string) => String(d).charAt(0).toUpperCase() + String(d).slice(1)).join(', ')
      : '';

  const horLabel = s.horaInicio && s.horaFim ? s.horaInicio + ' às ' + s.horaFim : '';
  const borda = isPendente
    ? 'var(--amber)'
    : s.status === 'aprovada'
      ? 'var(--green)'
      : s.status === 'expirada'
        ? 'var(--text3)'
      : 'var(--red)';

  return (
    '<div class="notif-item tipo-solicit" style="border-left:3px solid ' +
    borda +
    ';">' +
    '<div style="display:flex;justify-content:space-between;align-items:flex-start;margin-bottom:6px">' +
    '<div>' +
    '<div class="ni-title">' +
    esc(inst ? inst.nome : 'Instrutor') +
    '</div>' +
    '<div style="font-size:.75rem;color:var(--text3)">' +
    fmtDateTime(s.criadaEm) +
    '</div>' +
    '</div>' +
    statusBadge +
    '</div>' +
    '<div style="display:grid;grid-template-columns:1fr 1fr;gap:6px;font-size:.82rem;margin-bottom:6px">' +
    '<div><span style="color:var(--text3)">Sala</span><br><strong>' +
    esc(sala ? sala.nome : '—') +
    '</strong>' +
    (sala
      ? '<span style="font-size:.72rem;color:var(--text3)"> · ' +
        esc(sala.bloco || '') +
        (sala.andar ? ' · ' + esc(sala.andar) : '') +
        '</span>'
      : '') +
    '</div>' +
    '<div><span style="color:var(--text3)">Data</span><br><strong>' +
    dataLabel +
    '</strong>' +
    (diasLabel
      ? '<div style="font-size:.72rem;color:var(--text3)">' + diasLabel + '</div>'
      : '') +
    '</div>' +
    '<div><span style="color:var(--text3)">Turno(s)</span><br><strong>' +
    esc(turnosStr) +
    '</strong>' +
    (horLabel
      ? '<div style="font-size:.72rem;color:var(--text3)">' + horLabel + '</div>'
      : '') +
    '</div>' +
    '<div><span style="color:var(--text3)">Turma</span><br>' +
    (turma
      ? '<strong>' +
        esc(turma.nome) +
        '</strong><div style="font-size:.72rem;color:var(--text3)">' +
        esc(turma.curso || '') +
        '</div>'
      : '<span style="color:var(--text3)">—</span>') +
    '</div>' +
    '</div>' +
    (s.motivo
      ? '<div style="font-size:.78rem;color:var(--text2);background:var(--surface2);padding:6px 10px;border-radius:6px;margin-bottom:8px"><i class="ph ph-chat-text"></i> ' +
        esc(s.motivo) +
        '</div>'
      : '') +
    (diagnostico.rotulos.length
      ? '<div class="solic-indicadores">' +
        diagnostico.rotulos.map((r) => `<span class="solic-indicador">${esc(r)}</span>`).join('') +
        '</div>'
      : '') +
     (isPendente
      ? '<div class="solic-acoes">' +
        `<button class="btn btn-success btn-sm" ${diagnostico.impedimentos.length ? 'disabled title="' + esc(diagnostico.impedimentos.join(' ')) + '"' : `data-action="responderSolic" data-arg="${s.id}" data-arg2="aprovada"`}><i class="ph ph-check"></i> Aprovar</button>` +
         `<button class="btn btn-danger btn-sm" data-action="abrirRecusaSolic" data-arg="${s.id}"><i class="ph ph-x"></i> Recusar</button>` +
         `<button class="btn btn-ghost btn-sm" data-action="cancelarSolic" data-arg="${s.id}"><i class="ph ph-prohibit"></i> Cancelar</button>` +
        '</div>' +
        (diagnostico.impedimentos.length
          ? '<div class="solic-impedimento"><i class="ph ph-warning-circle"></i> ' + esc(diagnostico.impedimentos.join(' ')) + '</div>'
          : '') +
        (recusaSolicId === s.id
          ? '<div class="solic-recusa"><label for="motivoRecusaSolic">Motivo da recusa (opcional)</label><textarea id="motivoRecusaSolic" rows="3" ' + (recusaSalvando ? 'disabled ' : '') + '></textarea><div class="solic-sugestoes">' +
            ['Data já passou', 'Solicitação duplicada', 'Conflito de horário'].map((r) => `<button class="btn btn-ghost btn-sm" data-action="sugerirRecusaSolic" data-arg="${esc(r)}"${recusaSalvando ? ' disabled' : ''}>${esc(r)}</button>`).join('') +
            '</div>' +
            (recusaErro ? `<div class="solic-erro" role="alert"><i class="ph ph-warning-circle"></i> ${esc(recusaErro)}</div>` : '') +
            '<div class="solic-recusa-acoes"><button class="btn btn-ghost btn-sm" data-action="cancelarRecusaSolic"' + (recusaSalvando ? ' disabled' : '') + '>Cancelar</button><button class="btn btn-danger btn-sm" data-action="confirmarRecusaSolic" data-arg="' + s.id + '"' + (recusaSalvando ? ' disabled' : '') + '>' + (recusaSalvando ? '<i class="ph ph-circle-notch"></i> Recusando…' : 'Confirmar recusa') + '</button></div></div>'
          : '')
          + (cancelamentoSolicId === s.id
            ? '<div class="solic-recusa solic-cancelamento">' +
              '<strong class="solic-cancelamento-titulo">Cancelar solicitação</strong>' +
              '<p class="txt2" style="margin:2px 0 6px">Informe o motivo do cancelamento (opcional).</p>' +
              `<label for="motivoCancelamentoSolic">Motivo do cancelamento (opcional)</label>` +
              `<textarea id="motivoCancelamentoSolic" rows="3" placeholder="Opcional"${cancelamentoSalvando ? ' disabled' : ''}>${esc(cancelamentoMotivoPadrao)}</textarea>` +
              (cancelamentoErro ? `<div class="solic-erro" role="alert"><i class="ph ph-warning-circle"></i> ${esc(cancelamentoErro)}</div>` : '') +
              '<div class="solic-recusa-acoes">' +
              `<button class="btn btn-ghost btn-sm" data-action="fecharCancelamentoSolic"${cancelamentoSalvando ? ' disabled' : ''}>Voltar</button>` +
              `<button class="btn btn-danger btn-sm" data-action="confirmarCancelamentoSolic" data-arg="${s.id}"${cancelamentoSalvando ? ' disabled' : ''}>` +
              (cancelamentoSalvando ? '<i class="ph ph-circle-notch"></i> Cancelando…' : '<i class="ph ph-prohibit"></i> Confirmar cancelamento') +
              '</button></div></div>'
            : '')
       : s.resposta
        ? '<div style="margin-top:8px;border-left:3px solid ' +
          (s.status === 'aprovada' ? 'var(--green)' : 'var(--red)') +
          ';background:var(--surface2);padding:6px 10px;border-radius:6px">' +
          '<div style="font-size:.72rem;font-weight:700;color:' +
          (s.status === 'aprovada' ? 'var(--green)' : 'var(--red)') +
          '"><i class="ph ph-chat-circle-dots"></i> Resposta do coordenador' +
          (s.respondidaEm ? ' · ' + fmtDateTime(s.respondidaEm) : '') +
          '</div>' +
          '<div style="font-size:.78rem;color:var(--text2);margin-top:2px">' +
          esc(s.resposta) +
          '</div>' +
          '</div>'
         : '') +
    (s.datasExpiradas?.length
      ? '<div class="solic-impedimento">Datas expiradas: ' + s.datasExpiradas.map((data) => esc(data.data)).join(', ') + '</div>'
      : '') +
    '</div>'
  );
}

/** Aprova ou recusa uma solicitacao; ao aprovar cria a reserva por turno. */
export async function responderSolic(
  id: number,
  status: StatusSolicitacao,
): Promise<void> {
  if (!Number.isSafeInteger(id) || id <= 0) {
    toast('Solicitação sem ID persistido válido. Sincronize antes de continuar.', 'erro');
    return;
  }
  try {
    await responderSolicAsync(id, status === 'aprovada' ? 'aprovar' : 'recusar');
    toast(`Solicitação ${status}!`, 'ok');
  } catch (err) {
    console.error('Erro ao responder solicitação:', err);
    toast('Erro ao processar. Tente novamente.', 'erro');
  }

  rdSolics();
  atualizarBadges();
  popularFiltrosMapa();
  rdMapa();
}

// --- Cancelamento: interface propria (substitui o `window.prompt` nativo) ---
let cancelamentoSolicId: number | null = null;
let cancelamentoMotivoPadrao = '';
let cancelamentoSalvando = false;
let cancelamentoErro: string | null = null;

/**
 * Classifica qualquer erro de mutacao numa mensagem exibivel sem vazar
 * tokens, senhas ou detalhes internos: `ErroApi` usa a mensagem de negocio do
 * backend; timeout e falha de rede ganham textos proprios; o resto cai no
 * fallback informado.
 */
export function mensagemDeFalhaDeOperacao(erro: unknown, fallback: string): string {
  if (erro instanceof ErroApi) return erro.message;
  if (erro instanceof Error) {
    const tipo = String(erro.name || '');
    const msg = String(erro.message || '');
    if (tipo === 'AbortError' || /timeout|timed out/i.test(msg)) {
      return 'Tempo de conexão esgotado. Verifique a rede e tente novamente.';
    }
    if (erro instanceof TypeError || /fetch|network|failed to fetch|load failed/i.test(msg)) {
      return 'Falha de conexão com o servidor. Tente novamente.';
    }
    if (msg) return msg;
  }
  return fallback;
}

/** Abre a interface de cancelamento (sem diálogo nativo). */
export function cancelarSolic(id: number): void {
  if (!Number.isSafeInteger(id) || id <= 0) {
    toast('Solicitação sem ID persistido válido. Sincronize antes de continuar.', 'erro');
    return;
  }
  const solicitacao = getSolics().find((item) => item.id === id);
  const duplicada = solicitacao && getSolics().find((item) =>
    item.id !== id && item.status === 'pendente' && item.instrutorId === solicitacao.instrutorId
      && item.unidadeId === solicitacao.unidadeId && item.salaId === solicitacao.salaId
      && (item.turmaId ?? null) === (solicitacao.turmaId ?? null)
      && String(item.dataInicio || item.data) === String(solicitacao.dataInicio || solicitacao.data)
      && String(item.dataFim || item.data) === String(solicitacao.dataFim || solicitacao.data),
  );
  cancelamentoMotivoPadrao = duplicada ? `Solicitação duplicada da solicitação #${duplicada.id}` : '';
  cancelamentoSolicId = id;
  cancelamentoSalvando = false;
  cancelamentoErro = null;
  rdSolics();
}

/** Volta sem executar a operacao de cancelamento. */
export function fecharCancelamentoSolic(): void {
  if (cancelamentoSalvando) return;
  cancelamentoSolicId = null;
  cancelamentoErro = null;
  rdSolics();
}

/** Confirma o cancelamento somente apos o clique do usuario. */
export async function confirmarCancelamentoSolic(id: number): Promise<void> {
  if (cancelamentoSalvando) return;
  const campo = tryById<HTMLTextAreaElement>('motivoCancelamentoSolic');
  const digitado = (campo?.value ?? '').trim();
  // Contrato atual da API: motivo opcional; sem texto envia null (nao string vazia).
  const motivo = digitado || cancelamentoMotivoPadrao || undefined;
  cancelamentoSalvando = true;
  cancelamentoErro = null;
  rdSolics();
  try {
    await cancelarSolicAsync(id, motivo);
    cancelamentoSolicId = null;
    cancelamentoSalvando = false;
    toast('Solicitação cancelada.', 'ok');
    rdSolics();
    atualizarBadges();
    popularFiltrosMapa();
    rdMapa();
  } catch (err) {
    console.error('Erro ao cancelar solicitação:', err instanceof Error ? err.message : err);
    cancelamentoSalvando = false;
    cancelamentoErro = mensagemDeFalhaDeOperacao(err, 'Erro ao cancelar. Tente novamente.');
    rdSolics();
  }
}

export function abrirRecusaSolic(id: number): void {
  recusaSolicId = id;
  rdSolics();
}

export function cancelarRecusaSolic(): void {
  recusaSolicId = null;
  rdSolics();
}

export function sugerirRecusaSolic(motivo: string): void {
  const campo = tryById<HTMLTextAreaElement>('motivoRecusaSolic');
  if (campo) campo.value = motivo;
}

export async function confirmarRecusaSolic(id: number): Promise<void> {
  const campo = tryById<HTMLTextAreaElement>('motivoRecusaSolic');
  const motivo = campo?.value.trim() ?? '';
  if (recusaSalvando) return;
  recusaSalvando = true;
  recusaErro = null;
  rdSolics();
  try {
    await responderSolicAsync(id, 'recusar', motivo);
    recusaSolicId = null;
    recusaSalvando = false;
    toast('Solicitação recusada!', 'ok');
    await initDados(true);
    rdSolics();
    atualizarBadges();
  } catch (erro) {
    // O formulario permanece aberto com o texto digitado; a causa tecnica vai
    // para o console e a mensagem classificada aparece dentro da propria
    // interface (nem toda falha vem do backend como ErroApi — rede/timeout
    // chegam como erro de fetch).
    console.error('Erro ao recusar solicitação:', erro instanceof Error ? erro.message : erro);
    recusaSalvando = false;
    recusaErro = mensagemDeFalhaDeOperacao(erro, 'Erro ao recusar solicitação.');
    rdSolics();
  }
}

// ---------------------------------------------------------------------------
// Notificacoes e badges
// ---------------------------------------------------------------------------

const NOTIF_ICONS: Record<string, string> = {
  info: '<i class="ph ph-info"></i>',
  aviso: '<i class="ph ph-warning"></i>',
  chave: '<i class="ph ph-key"></i>',
  solicit: '<i class="ph ph-clipboard-text"></i>',
  reserva: '<i class="ph ph-calendar"></i>',
  aprovada: '<i class="ph ph-check-circle"></i>',
  recusada: '<i class="ph ph-x-circle"></i>',
  erro: '<i class="ph ph-warning-circle"></i>',
};

/** Lista as notificacoes do coordenador. */
export function rdNotifs(): void {
  const list = getNotifsPara('coordenador', uid());
  const cont = byId('listaNotifs');
  if (!list.length) {
    cont.innerHTML = '<p class="txt2">Sem notificações.</p>';
    return;
  }

  const naoLidas = list.filter((n) => !n.lida).length;
  const header =
    naoLidas > 0
      ? '<div style="display:flex;justify-content:flex-end;margin-bottom:12px">' +
        '<button class="btn btn-ghost btn-sm" data-action="marcarTodasLidasLocal">Marcar todas como lidas</button>' +
        '</div>'
      : '';

  cont.innerHTML =
    header +
    list
      .map((n) => {
        const tipo = n.tipo || 'info';
        const titulo = n.titulo || 'Notificação';
        const msg = n.msg || n.mensagem || '';
        const icone = NOTIF_ICONS[tipo] ?? NOTIF_ICONS.info;
        return (
          '<div class="notif-item tipo-' +
          tipo +
          (n.lida ? '' : ' nao-lida') +
          '">' +
          '<div style="display:flex;align-items:flex-start;gap:10px">' +
          '<span style="font-size:1.2rem;flex-shrink:0;margin-top:1px">' +
          icone +
          '</span>' +
          '<div style="flex:1">' +
          '<div class="ni-title">' +
          esc(titulo) +
          '</div>' +
          '<div class="ni-msg">' +
          esc(msg) +
          '</div>' +
          '<div class="ni-time">' +
          fmtDateTime(n.criadaEm) +
          '</div>' +
          '</div>' +
          '</div>' +
          '</div>'
        );
      })
      .join('');

  marcarTodasLidas('coordenador', uid());
  atualizarBadges();
}

/** Marca todas as notificacoes do coordenador como lidas e re-renderiza. */
export function marcarTodasLidasLocal(): void {
  marcarTodasLidas('coordenador', uid());
  rdNotifs();
}

/** Atualiza os badges de notificacoes e solicitacoes pendentes. */
export function atualizarBadges(): void {
  const nc = countNaoLidas('coordenador', uid());
  const bn = tryById('badgeNotif');
  if (bn !== null) {
    bn.textContent = String(nc);
    bn.style.display = nc ? '' : 'none';
  }
  const sp = getSolics().filter(
    (s) => s.unidadeId === uid() && s.status === 'pendente',
  ).length;
  const bs = tryById('badgeSolic');
  if (bs !== null) {
    bs.textContent = String(sp);
    bs.style.display = sp ? '' : 'none';
  }
}
/**
 * Cancela a edicao de uma reserva e fecha o modal.
 *
 * No HTML legado isto era um `onclick` com duas sentencas encadeadas
 * (`_editReservaId=null;modalFechar('modalRes')`). O padrao `data-action` aceita
 * um nome de acao por atributo, entao as duas operacoes viraram esta funcao.
 */
export function cancelarEdicaoReserva(): void {
  editReservaId = null;
  modalFechar('modalRes');
}
