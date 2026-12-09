/**
 * Camada de dados do Conecta-Senac (frontend web).
 *
 * Conversao tipada do antigo `storage.js`. Nenhuma regra de negocio foi
 * alterada: os mesmos nomes, os mesmos valores padrao, a mesma ordem de
 * persistencia e o mesmo contrato com o servidor Node.
 *
 * Fontes:
 *  - persistencia local: `localStorage` (espelho de trabalho offline);
 *  - fonte da verdade:    `GET /api/dados` em `server/index.js`.
 */

import {
  buscarDados,
  buscarUnidadesPublicas,
  EH_MODO_MOCK,
  ErroApi,
  extrairUsuarioLogin,
  listarHistoricoChaves,
  login as loginRemoto,
  obterToken,
  registrarDevolucaoChaveApi,
  registrarRetiradaChaveApi,
  salvarToken,
  sincronizar,
  type FiltrosHistoricoChave,
} from './api';
import { gerarSeedInicial } from './seed';
import { getSessao } from './theme';
import type {
  AcaoHistoricoChave,
  Atualizar,
  Chave,
  HistoricoChave,
  NovaChave,
  NovaNotificacao,
  NovaReserva,
  NovaSolicitacao,
  NovaSolicitacao as _NovaSolicitacao,
  NovoUsuario,
  NovoUnidade,
  NovoSala,
  NovoTurma,
  Notificacao,
  Perfil,
  Reserva,
  Sala,
  Sessao,
  Solicitacao,
  StatusManualSala,
  Turma,
  Unidade,
  Usuario,
} from '../types';

// ---------------------------------------------------------------------------
// Chaves de persistencia local
// ---------------------------------------------------------------------------

/** Chaves usadas no `localStorage` — NAO alterar (ha dados em producao). */
export const K = {
  usuarios: 'sn_v6_usuarios',
  unidades: 'sn_v6_unidades',
  salas: 'sn_v6_salas',
  turmas: 'sn_v6_turmas',
  reservas: 'sn_v6_reservas',
  chaves: 'sn_v6_chaves',
  historicoChaves: 'sn_v6_historico_chaves',
  notificacoes: 'sn_v6_notificacoes',
  solicitacoes: 'sn_v6_solicitacoes',
  sessao: 'sn_v6_sessao',
  tema: 'sn_v6_tema',
  init: 'sn_v6_init_v1',
} as const;

/** Nomes das coleções espelhadas em cache. */
export const COLECOES = [
  'usuarios',
  'unidades',
  'salas',
  'turmas',
  'reservas',
  'chaves',
  'notificacoes',
  'solicitacoes',
] as const;

type Colecao = (typeof COLECOES)[number];

/** Forma do espelho em memoria. */
export interface CacheDados {
  usuarios: Usuario[];
  unidades: Unidade[];
  salas: Sala[];
  turmas: Turma[];
  reservas: Reserva[];
  chaves: Chave[];
  historicoChaves: HistoricoChave[];
  notificacoes: Notificacao[];
  solicitacoes: Solicitacao[];
  loaded: boolean;
  loadingPromise: Promise<CacheDados> | null;
  /**
   * Ids removidos localmente aguardando propagacao ao servidor. O merge de
   * `/api/sinc` e por id; sem esta fila, exclusoes offline seria
   * ressuscitadas na proxima sincronizacao.
   */
  _remocoes: Partial<Record<Colecao, number[]>>;
}

/** Espelho em memoria dos dados (leitura livre para depuracao). */
export const CACHE: CacheDados = {
  usuarios: [],
  unidades: [],
  salas: [],
  turmas: [],
  reservas: [],
  chaves: [],
  historicoChaves: [],
  notificacoes: [],
  solicitacoes: [],
  loaded: false,
  loadingPromise: null,
  _remocoes: {},
};

// ---------------------------------------------------------------------------
// Persistencia local
// ---------------------------------------------------------------------------

/** Le e desserializa uma chave do localStorage (`[]` em caso de erro). */
function lv<T>(key: string): T[] {
  try {
    const bruto = localStorage.getItem(key);
    if (!bruto) return [];
    const dados: unknown = JSON.parse(bruto);
    return Array.isArray(dados) ? (dados as T[]) : [];
  } catch {
    return [];
  }
}

/** Serializa e grava uma chave do localStorage (silencia quota/erro). */
function sv(key: string, valor: unknown): void {
  try {
    localStorage.setItem(key, JSON.stringify(valor));
  } catch {
    /* quota cheia / modo privado: o cache em memoria continua valendo */
  }
}

/** Proximo id livre de uma colecao (max + 1, como no legado). */
function nextId(lista: Array<{ id: number }>): number {
  return lista.reduce((mx, x) => Math.max(mx, Number(x.id) || 0), 0) + 1;
}

/** Copia ordenada por id. */
export function sortById<T extends { id: number }>(lista: T[]): T[] {
  return [...lista].sort((a, b) => Number(a.id || 0) - Number(b.id || 0));
}

/** Normaliza um perfil para minusculas (como gravado no banco). */
export function lowerPerfil(v: unknown): string {
  return String(v ?? '').toLowerCase();
}

/** Recarrega o cache a partir do `localStorage` (aplicando o seed inicial caso esteja vazio). */
export function loadCache(): void {
  CACHE.usuarios = lv<Usuario>(K.usuarios);
  CACHE.unidades = lv<Unidade>(K.unidades);
  CACHE.salas = lv<Sala>(K.salas);
  CACHE.turmas = lv<Turma>(K.turmas);
  CACHE.reservas = lv<Reserva>(K.reservas);
  CACHE.chaves = lv<Chave>(K.chaves);
  CACHE.historicoChaves = lv<HistoricoChave>(K.historicoChaves);
  CACHE.notificacoes = lv<Notificacao>(K.notificacoes);
  CACHE.solicitacoes = lv<Solicitacao>(K.solicitacoes);

  if (CACHE.unidades.length === 0) {
    const seed = gerarSeedInicial();
    COLECOES.forEach((chave) => {
      if (CACHE[chave].length === 0) {
        (CACHE[chave] as unknown[]) = seed[chave] as unknown[];
        sv(K[chave], seed[chave]);
      }
    });
  }
}

/** Grava a colecao no localStorage e a propaga ao servidor. */
function persist(key: Colecao): void {
  sv(K[key], CACHE[key]);
  pushColecao(key);
}

/** Coloca um id na fila de remocoes pendentes. */
function marcarRemovido(key: Colecao, id: number): void {
  if (!CACHE._remocoes[key]) CACHE._remocoes[key] = [];
  const fila = CACHE._remocoes[key] as number[];
  if (fila.indexOf(id) === -1) fila.push(id);
}

/**
 * Envia a colecao alterada + remocoes pendentes ao servidor central, em
 * segundo plano (merge por id em `/api/sinc`). Se o servidor estiver fora do
 * ar, as remocoes permanecem na fila para a proxima tentativa.
 */
function pushColecao(key: Colecao): void {
  const itens = CACHE[key] as unknown[] | undefined;
  if (!itens) return;

  try {
    const remocoes: Partial<Record<Colecao, number[]>> = {};
    const fila = CACHE._remocoes[key];
    if (fila && fila.length) remocoes[key] = fila;

    sincronizar({ alteracoes: { [key]: itens }, remocoes })
      .then((res) => {
        delete CACHE._remocoes[key];
        if (res && typeof res === 'object' && 'banco' in res) {
          const banco = (res as { banco?: Record<string, unknown> }).banco;
          if (banco && Array.isArray(banco[key])) {
            (CACHE[key] as unknown[]) = banco[key] as unknown[];
            sv(K[key], banco[key]);
          }
        }
      })
      .catch((err: unknown) => {
        /* Se o servidor rejeitou a sincronizacao com status HTTP (4xx/5xx),
           recarrega o estado integro do servidor para nao contaminar o cache. */
        if (err && typeof err === 'object' && 'status' in err) {
          void sincronizarServidor();
        }
      });
  } catch {
    /* nunca interrompe a operacao local */
  }
}

/**
 * Sincroniza com o servidor central (fonte da verdade web + mobile):
 *  1) propaga remocoes pendentes feitas offline;
 *  2) baixa o banco completo do servidor e substitui cache + localStorage.
 *
 * IMPORTANTE: nao envia o cache local em massa — isso sobrescreveria o banco
 * central com dados divergentes. Cada alteracao local ja foi (ou sera)
 * propagada por {@link pushColecao}.
 */
export async function sincronizarServidor(): Promise<void> {
  // Sem token JWT nao ha o que sincronizar: /api/dados exige autenticacao e a
  // chamada retornaria 401 (logado antes como "modo offline"/"sessao expirada",
  // mensagem enganosa na tela de login, que roda este fluxo antes do login).
  // Antes do login, buscar somente as unidades publicas para preencher o
  // seletor; o banco completo continua protegido por JWT.
  if (!obterToken()) {
    try {
      const unidades = await buscarUnidadesPublicas();
      if (Array.isArray(unidades) && unidades.length > 0) {
        CACHE.unidades = unidades;
        sv(K.unidades, unidades);
      }
    } catch {
      /* API indisponivel: preserva o cache/seed local e segue offline. */
    }
    return;
  }
  try {
    if (CACHE._remocoes && Object.keys(CACHE._remocoes).length) {
      const remocoes: Partial<Record<Colecao, number[]>> = {};
      Object.keys(CACHE._remocoes).forEach((chave) => {
        const fila = CACHE._remocoes[chave as Colecao];
        if (fila && fila.length) remocoes[chave as Colecao] = fila;
      });

      if (Object.keys(remocoes).length) {
        await sincronizar({ alteracoes: {}, remocoes });
        CACHE._remocoes = {};
      }
    }

    const remoto = await buscarDados();

    COLECOES.forEach((chave) => {
      const dados = remoto[chave];
      if (Array.isArray(dados)) {
        (CACHE[chave] as unknown[]) = dados as unknown[];
        sv(K[chave], dados);
      }
    });

    console.log('[web] Banco sincronizado com o servidor central.');
  } catch (err) {
    console.warn('[web] Sincronizacao falhou (modo offline):', err);
  }
}

// ---------------------------------------------------------------------------
// Leitura — Usuarios
// ---------------------------------------------------------------------------

export function getUsuarios(): Usuario[] {
  return [...CACHE.usuarios];
}

export function getUsuarioById(id: number | string): Usuario | null {
  return CACHE.usuarios.find((u) => String(u.id) === String(id)) ?? null;
}

/** Alias historico mantido por compatibilidade. */
export function getUserById(id: number | string): Usuario | null {
  return getUsuarioById(id);
}

export function getUsersByPerfil(perfil: Perfil | string): Usuario[] {
  const alvo = lowerPerfil(perfil);
  return CACHE.usuarios.filter((u) => lowerPerfil(u.perfil) === alvo);
}

/** Alias historico mantido por compatibilidade. */
export function getUsuariosByPerfil(perfil: Perfil | string): Usuario[] {
  return getUsersByPerfil(perfil);
}

// ---------------------------------------------------------------------------
// Leitura — Unidades
// ---------------------------------------------------------------------------

export function getUnidades(): Unidade[] {
  return [...CACHE.unidades];
}

export function getUnidadeById(id: number | string | null | undefined): Unidade | null {
  if (id === null || id === undefined || id === '') return null;
  return CACHE.unidades.find((u) => String(u.id) === String(id)) ?? null;
}

/**
 * Unidade que deve ser gravada em um registro quando a tela nao tem uma.
 *
 * <p>Este e o ponto que resolvia o "unidadeId perdido": o legado gravava
 * `undefined` (o cast `as number` do TypeScript mentia em runtime) e o
 * registro naso aparecia em nenhum filtro por unidade, virando orfao.
 *
 * <p>Ordem de resolucao:
 * <ol>
 *   <li>unidade da sessao (o usuario logado);</li>
 *   <li>primeira unidade cadastrada (evita orfao no modo demonstracao,
 *       em que nao ha sessao);</li>
 *   <li>{@code 0} — sentinela explicito, melhor que {@code undefined}
 *       silencioso, porque o filtro por unidade consegue detecta-lo.</li>
 * </ol>
 */
export function unidadePadrao(): number {
  const sessao = getSessao();
  if (sessao && sessao.unidadeId) return Number(sessao.unidadeId);
  const primeira = CACHE.unidades[0];
  if (primeira) return Number(primeira.id);
  return 0;
}

/**
 * Registros que ainda apontam para uma unidade.
 *
 * <p>Usado pela tela de administracao para impedir a exclusao de uma unidade
 * que ainda tem salas, turmas, reservas, chaves ou solicitacoes — sem isso
 * o banco fica com referencias orfas (as colunas nao tem chave estrangeira).
 */
export function referenciasDaUnidade(unidadeId: number | string): string[] {
  const alvo = String(unidadeId);
  const conta = <T extends { unidadeId?: number | null }>(lista: T[]): number =>
    lista.filter((r) => String(r.unidadeId) === alvo).length;
  const pendencias: string[] = [];
  if (conta(CACHE.usuarios) > 0) pendencias.push('usuarios');
  if (conta(CACHE.salas) > 0) pendencias.push('salas');
  if (conta(CACHE.turmas) > 0) pendencias.push('turmas');
  if (conta(CACHE.reservas) > 0) pendencias.push('reservas');
  if (conta(CACHE.chaves) > 0) pendencias.push('chaves');
  if (conta(CACHE.solicitacoes) > 0) pendencias.push('solicitacoes');
  return pendencias;
}

// ---------------------------------------------------------------------------
// Leitura — Salas
// ---------------------------------------------------------------------------

export function getSalas(): Sala[] {
  return [...CACHE.salas];
}

export function getSalaById(id: number | string | null | undefined): Sala | null {
  if (id === null || id === undefined || id === '') return null;
  return CACHE.salas.find((s) => String(s.id) === String(id)) ?? null;
}

/**
 * Compara dois `unidadeId` de forma tolerante ao tipo.
 *
 * <p>Era o ponto de falha da entidade Unidade: as telas comparavam
 * `registro.unidadeId === uid()` (igualdade estrita). Com `uid()` nulo
 * (sessao sem unidade) a comparacao dava sempre `false` e a lista saia
 * VAZIA; e com o id vindo como texto do servidor (`"1001"`) o `===` tambem
 * falhava. Aqui a comparacao e feita por texto, e dois ids ausentes
 * (<code>null</code>/<code>undefined</code>) nao sao consideredos iguais —
 * um registro sem unidade e um registro orfao, nunca pertence a uma unidade.
 */
export function mesmaUnidade(
  a: number | string | null | undefined,
  b: number | string | null | undefined,
): boolean {
  if (a === null || a === undefined || a === '') return false;
  if (b === null || b === undefined || b === '') return false;
  return String(a) === String(b);
}

/**
 * Unidade da sessao logada, ou `null` quando nao ha sessao/unidade.
 *
 * <p>Use `mesmaUnidade(x.unidadeId, unidadeDaSessao())` para filtrar.
 */
export function unidadeDaSessao(): number | null {
  const sess = getSessao();
  if (!sess || sess.unidadeId === null || sess.unidadeId === undefined) return null;
  return Number(sess.unidadeId);
}

export function getSalasByUnidade(uid: number | string | null | undefined): Sala[] {
  if (uid === null || uid === undefined || uid === '') return [];
  return CACHE.salas.filter((s) => mesmaUnidade(s.unidadeId, uid));
}

// ---------------------------------------------------------------------------
// Leitura — Turmas
// ---------------------------------------------------------------------------

export function getTurmas(): Turma[] {
  return [...CACHE.turmas];
}

export function getTurmaById(id: number | string | null | undefined): Turma | null {
  if (id === null || id === undefined || id === '') return null;
  return CACHE.turmas.find((t) => String(t.id) === String(id)) ?? null;
}

// ---------------------------------------------------------------------------
// Leitura — Reservas
// ---------------------------------------------------------------------------

export function getReservas(): Reserva[] {
  return [...CACHE.reservas];
}

export function getReservaById(id: number | string | null | undefined): Reserva | null {
  if (id === null || id === undefined || id === '') return null;
  return CACHE.reservas.find((r) => String(r.id) === String(id)) ?? null;
}

// ---------------------------------------------------------------------------
// Leitura — Chaves
// ---------------------------------------------------------------------------

export function getChaves(): Chave[] {
  return [...CACHE.chaves];
}

export function getChaveById(id: number | string | null | undefined): Chave | null {
  if (id === null || id === undefined || id === '') return null;
  return CACHE.chaves.find((c) => String(c.id) === String(id)) ?? null;
}

// ---------------------------------------------------------------------------
// Leitura — Notificacoes
// ---------------------------------------------------------------------------

export function getNotifs(): Notificacao[] {
  return [...CACHE.notificacoes];
}

/**
 * Notificacoes visiveis para um perfil/unidade.
 *
 * Regras preservadas do legado: (1) destinatario direto (`paraId`) tem
 * precedencia; (2) caso contrario, vale `paraPerfil`; (3) `unidadeId` so
 * filtra quando ambos os lados estao preenchidos.
 */
export function getNotifsPara(perfil: Perfil | string, unidadeId?: number | string | null): Notificacao[] {
  const sess = getSessao();
  const pn = lowerPerfil(perfil);

  return CACHE.notificacoes.filter((n) => {
    if (sess && n.paraId && String(n.paraId) === String(sess.id)) return true;

    if (n.paraPerfil && lowerPerfil(n.paraPerfil) === pn) {
      return !n.unidadeId || !unidadeId || mesmaUnidade(n.unidadeId, unidadeId);
    }

    return false;
  });
}

// ---------------------------------------------------------------------------
// Leitura — Solicitacoes
// ---------------------------------------------------------------------------

export function getSolics(): Solicitacao[] {
  return [...CACHE.solicitacoes];
}

// ---------------------------------------------------------------------------
// Autenticacao
// ---------------------------------------------------------------------------

/**
 * Autentica um usuario.
 *
 * 1) valida no servidor central (mesmo banco usado pelo mobile);
 * 2) em caso de falha/indisponibilidade, valida contra o cache local.
 */
export async function loginUser(email: string, senha: string): Promise<Usuario | null> {
  try {
    const resposta = await loginRemoto(email, senha);
    const usuario = extrairUsuarioLogin(resposta);
    if (usuario) {
      // armazena o token JWT para uso nas proximas requisicoes
      const token = (resposta as { token?: string }).token;
      if (token) {
        salvarToken(token);
        await sincronizarServidor();
      }
      return usuario;
    }
  } catch (e) {
    // 401 = credenciais invalidas ou sessao expirada: nao cai para offline
    if (e instanceof Error && 'status' in e && (e as { status: number }).status === 401) {
      salvarToken(null);
      return null;
    }
    /* offline: cai para a validacao local */
  }

  // Modo offline (servidor inacessivel / cold start timeout):
  // Consulta o usuario no cache/seed local. Se o registro em cache tiver senha
  // definida, compara com a senha informada; se estiver vazio (seed seguro),
  // permite o acesso offline para o e-mail cadastrado.
  const alvo = email.toLowerCase();
  const u = CACHE.usuarios.find(
    (x) => (x.email ?? '').toLowerCase() === alvo,
  );
  if (u && (!u.senha || u.senha === senha)) {
    return { ...u };
  }

  return null;
}

// ---------------------------------------------------------------------------
// CRUD — Usuarios
// ---------------------------------------------------------------------------

export async function addUser(dados: NovoUsuario & { nome: string; email: string; perfil: Perfil | string; unidadeId: number }): Promise<Usuario> {
  const item: Usuario = {
    ...dados,
    id: nextId(CACHE.usuarios),
    perfil: lowerPerfil(dados.perfil) as Perfil,
  };
  CACHE.usuarios.push(item);
  persist('usuarios');
  return item;
}

export async function addUsuario(dados: NovoUsuario & { nome: string; email: string; perfil: Perfil | string; unidadeId: number }): Promise<Usuario> {
  return addUser(dados);
}

export async function updUser(id: number | string, dados: Atualizar<Usuario>): Promise<Usuario | null> {
  const idx = CACHE.usuarios.findIndex((u) => String(u.id) === String(id));
  if (idx < 0) return null;

  const payload: Atualizar<Usuario> = { ...dados };
  if (payload.perfil) payload.perfil = lowerPerfil(payload.perfil) as Perfil;

  CACHE.usuarios[idx] = { ...CACHE.usuarios[idx], ...payload };
  persist('usuarios');
  return { ...CACHE.usuarios[idx] };
}

export async function updUsuario(id: number | string, dados: Atualizar<Usuario>): Promise<Usuario | null> {
  return updUser(id, dados);
}

export async function delUser(id: number | string): Promise<void> {
  CACHE.usuarios = CACHE.usuarios.filter((u) => String(u.id) !== String(id));
  marcarRemovido('usuarios', Number(id));
  persist('usuarios');
}

export async function delUsuario(id: number | string): Promise<void> {
  return delUser(id);
}

// ---------------------------------------------------------------------------
// CRUD — Unidades
// ---------------------------------------------------------------------------

export function addUnidade(d: NovoUnidade): Unidade {
  const item: Unidade = { ...d, id: nextId(CACHE.unidades) };
  CACHE.unidades.push(item);
  persist('unidades');
  return item;
}

export function updUnidade(id: number | string, d: Atualizar<Unidade>): Unidade | null {
  const idx = CACHE.unidades.findIndex((u) => String(u.id) === String(id));
  if (idx < 0) return null;
  CACHE.unidades[idx] = { ...CACHE.unidades[idx], ...d };
  persist('unidades');
  return { ...CACHE.unidades[idx] };
}

export function delUnidade(id: number | string): void {
  CACHE.unidades = CACHE.unidades.filter((u) => String(u.id) !== String(id));
  marcarRemovido('unidades', Number(id));
  persist('unidades');
}

// ---------------------------------------------------------------------------
// CRUD — Salas
// ---------------------------------------------------------------------------

/**
 * Entrada de `addSala`/`addTurma`.
 *
 * `unidadeId` e opcional porque as paginas de demonstracao (`dashboard.html`)
 * cadastram salas e turmas sem contexto de unidade — o legado tambem gravava o
 * registro sem esse campo.
 */
export type NovaSalaSemUnidade = Omit<NovoSala, 'unidadeId'> & { unidadeId?: number };
export type NovaTurmaSemUnidade = Omit<NovoTurma, 'unidadeId'> & { unidadeId?: number };

export function addSala(d: NovaSalaSemUnidade): Sala {
  const turnos = d.turnosDisponiveis ?? d.turnos ?? [];
  const item: Sala = {
    ...d,
    id: nextId(CACHE.salas),
    turnosDisponiveis: turnos,
    turnos,
    // Antes: `d.unidadeId as number` — o cast mascarava `undefined` em
    // runtime e a sala naso aparecia em nenhum filtro por unidade.
    unidadeId: d.unidadeId ?? unidadePadrao(),
  };
  CACHE.salas.push(item);
  persist('salas');
  return item;
}

export function updSala(id: number | string, d: Atualizar<Sala>): Sala | null {
  const idx = CACHE.salas.findIndex((s) => String(s.id) === String(id));
  if (idx < 0) return null;

  const turnos = d.turnosDisponiveis ?? d.turnos ?? CACHE.salas[idx].turnosDisponiveis ?? [];
  CACHE.salas[idx] = { ...CACHE.salas[idx], ...d, turnosDisponiveis: turnos, turnos };
  persist('salas');
  return { ...CACHE.salas[idx] };
}

export function updateSala(id: number | string, d: Atualizar<Sala>): Sala | null {
  return updSala(id, d);
}

export function delSala(id: number | string): void {
  CACHE.salas = CACHE.salas.filter((s) => String(s.id) !== String(id));
  marcarRemovido('salas', Number(id));
  persist('salas');
}

export function deleteSala(id: number | string): void {
  return delSala(id);
}

// ---------------------------------------------------------------------------
// CRUD — Turmas
// ---------------------------------------------------------------------------

/**
 * Cria uma turma. O legado sincroniza `nome` e `codigo` no mesmo valor
 * (regra de exibicao mantida — ver `docs/CASO_DE_USO.md` UC-06).
 */
export function addTurma(d: NovaTurmaSemUnidade): Turma {
  const nome = d.codigo || d.nome || '';
  const item:Turma = {
    ...d,
    id: nextId(CACHE.turmas),
    nome,
    codigo: nome,
    // Antes: `d.unidadeId as number` — mesma correcao de `addSala`.
    unidadeId: d.unidadeId ?? unidadePadrao(),
  };
  CACHE.turmas.push(item);
  persist('turmas');
  return item;
}

export function updTurma(id: number | string, d: Atualizar<Turma>): Turma | null {
  const idx = CACHE.turmas.findIndex((t) => String(t.id) === String(id));
  if (idx < 0) return null;
  CACHE.turmas[idx] = { ...CACHE.turmas[idx], ...d };
  persist('turmas');
  return { ...CACHE.turmas[idx] };
}

export function updateTurma(id: number | string, d: Atualizar<Turma>): Turma | null {
  return updTurma(id, d);
}

/**
 * Exclui uma turma e, em cascata no cliente, as reservas vinculadas.
 * (Regra do legado — ver `README.md` do frontend original.)
 */
export function delTurma(id: number | string): void {
  CACHE.turmas = CACHE.turmas.filter((t) => String(t.id) !== String(id));
  marcarRemovido('turmas', Number(id));

  CACHE.reservas = CACHE.reservas.filter((r) => String(r.turmaId) !== String(id));

  persist('turmas');
  persist('reservas');
}

export function deleteTurma(id: number | string): void {
  return delTurma(id);
}

// ---------------------------------------------------------------------------
// CRUD — Reservas
// ---------------------------------------------------------------------------

export function addReserva(d: NovaReserva): Reserva {
  const item: Reserva = {
    ...d,
    id: nextId(CACHE.reservas),
    status: d.status || 'ATIVA',
    unidadeId: d.unidadeId ?? unidadePadrao(),
  };
  CACHE.reservas.push(item);
  persist('reservas');
  return item;
}

export async function addReservaAsync(d: NovaReserva): Promise<Reserva> {
  return addReserva(d);
}

export function updReserva(id: number | string, d: Atualizar<Reserva>): Reserva | null {
  const idx = CACHE.reservas.findIndex((r) => String(r.id) === String(id));
  if (idx < 0) return null;
  CACHE.reservas[idx] = { ...CACHE.reservas[idx], ...d };
  persist('reservas');
  return { ...CACHE.reservas[idx] };
}

export function delReserva(id: number | string): void {
  CACHE.reservas = CACHE.reservas.filter((r) => String(r.id) !== String(id));
  marcarRemovido('reservas', Number(id));
  persist('reservas');
}

export function deleteReserva(id: number | string): void {
  return delReserva(id);
}

// ---------------------------------------------------------------------------
// CRUD — Chaves
// ---------------------------------------------------------------------------

export function addChave(d: NovaChave): Chave {
  const item: Chave = {
    ...d,
    id: nextId(CACHE.chaves),
    status: d.status || 'disponivel',
    unidadeId: d.unidadeId ?? unidadePadrao(),
  };
  CACHE.chaves.push(item);
  persist('chaves');
  return item;
}

export function updChave(id: number | string, d: Atualizar<Chave>): Chave | null {
  const idx = CACHE.chaves.findIndex((c) => String(c.id) === String(id));
  if (idx < 0) return null;
  CACHE.chaves[idx] = { ...CACHE.chaves[idx], ...d };
  persist('chaves');
  return { ...CACHE.chaves[idx] };
}

export function delChave(id: number | string): void {
  CACHE.chaves = CACHE.chaves.filter((c) => String(c.id) !== String(id));
  marcarRemovido('chaves', Number(id));
  persist('chaves');
}

export function deleteChave(id: number | string): void {
  return delChave(id);
}

/** Opcoes opcionais de auditoria para retirada/devolucao de chaves. */
export interface OpcoesMovimentacaoChave {
  operadorRecepcao?: string | null;
  observacao?: string | null;
}

/** Resultado da consulta de historico de chaves com origem explicita. */
export interface ResultadoHistoricoChaves {
  itens: HistoricoChave[];
  origem: 'api' | 'cache' | 'erro';
  erroMensagem?: string;
}

function resolverOperadorRecepcao(operador?: string | null): string | null {
  if (typeof operador === 'string' && operador.trim() !== '') {
    return operador.trim();
  }
  const sessao = getSessao();
  return sessao?.nome?.trim() ? sessao.nome.trim() : null;
}

function normalizarObservacao(observacao?: string | null): string | null {
  if (typeof observacao !== 'string') return null;
  const limpo = observacao.trim();
  return limpo !== '' ? limpo : null;
}

function ordenarHistoricoChaves(lista: HistoricoChave[]): HistoricoChave[] {
  return [...lista].sort((a, b) => {
    const tA = Date.parse(a.dataHora || '');
    const tB = Date.parse(b.dataHora || '');
    if (Number.isFinite(tA) && Number.isFinite(tB) && tB !== tA) {
      return tB - tA;
    }
    return Number(b.id || 0) - Number(a.id || 0);
  });
}

function atualizarChaveNoCacheLocal(chave: Chave): Chave {
  const idx = CACHE.chaves.findIndex((c) => String(c.id) === String(chave.id));
  if (idx >= 0) {
    CACHE.chaves[idx] = { ...CACHE.chaves[idx], ...chave };
  } else {
    CACHE.chaves.push(chave);
  }
  sv(K.chaves, CACHE.chaves);
  return idx >= 0 ? { ...CACHE.chaves[idx] } : { ...chave };
}

function registrarHistoricoChaveLocal(params: {
  chave: Chave;
  acao: AcaoHistoricoChave;
  statusAnterior: string;
  statusNovo: string;
  instrutorId: number | null;
  operadorRecepcao: string | null;
  observacao: string | null;
}): HistoricoChave {
  const sala = getSalaById(params.chave.salaId);
  const instrutor = params.instrutorId ? getUserById(params.instrutorId) : null;
  const registro: HistoricoChave = {
    id: nextId(CACHE.historicoChaves),
    chaveId: Number(params.chave.id),
    chaveCodigo: params.chave.codigo || '',
    salaId: params.chave.salaId ?? null,
    salaNome: sala ? sala.nome : null,
    unidadeId: params.chave.unidadeId ?? unidadePadrao(),
    acao: params.acao,
    statusAnterior: params.statusAnterior,
    statusNovo: params.statusNovo,
    instrutorId: params.instrutorId,
    instrutorNome: instrutor ? instrutor.nome : null,
    operadorRecepcao: params.operadorRecepcao,
    observacao: params.observacao,
    dataHora: new Date().toISOString(),
  };
  CACHE.historicoChaves = ordenarHistoricoChaves([registro, ...CACHE.historicoChaves]);
  sv(K.historicoChaves, CACHE.historicoChaves);
  return registro;
}

/** Le o historico de chaves armazenado localmente (cache offline). */
export function getHistoricoChavesLocal(filtros?: FiltrosHistoricoChave): HistoricoChave[] {
  let lista = [...CACHE.historicoChaves];
  if (filtros?.unidadeId !== undefined && filtros.unidadeId !== null) {
    lista = lista.filter((h) => mesmaUnidade(h.unidadeId, filtros.unidadeId));
  }
  if (filtros?.chaveId !== undefined && filtros.chaveId !== null) {
    lista = lista.filter((h) => String(h.chaveId) === String(filtros.chaveId));
  }
  return ordenarHistoricoChaves(lista);
}

/**
 * Busca o historico de movimentacoes de chaves usando `GET /api/chaves/historico`
 * como fonte principal, mantendo cache local atualizado para fallback offline.
 */
export async function buscarHistoricoChavesAsync(
  filtros?: FiltrosHistoricoChave,
): Promise<ResultadoHistoricoChaves> {
  try {
    const remoto = await listarHistoricoChaves(filtros);
    const itens = Array.isArray(remoto) ? ordenarHistoricoChaves(remoto) : [];

    if (!filtros?.chaveId) {
      if (filtros?.unidadeId !== undefined && filtros.unidadeId !== null) {
        const outrasUnidades = CACHE.historicoChaves.filter(
          (h) => !mesmaUnidade(h.unidadeId, filtros.unidadeId),
        );
        CACHE.historicoChaves = ordenarHistoricoChaves([...itens, ...outrasUnidades]);
      } else {
        CACHE.historicoChaves = itens;
      }
      sv(K.historicoChaves, CACHE.historicoChaves);
    }

    return { itens, origem: 'api' };
  } catch (err: unknown) {
    const erroMensagem =
      err instanceof Error && err.message
        ? err.message
        : 'Não foi possível carregar o histórico de chaves.';

    const podeUsarCache =
      !(err instanceof ErroApi) || (err.status === 404 && EH_MODO_MOCK);

    if (podeUsarCache) {
      const local = getHistoricoChavesLocal(filtros);
      if (local.length > 0) {
        return { itens: local, origem: 'cache', erroMensagem };
      }
    }

    return { itens: [], origem: 'erro', erroMensagem };
  }
}

/** Registra a retirada de uma chave por um instrutor (somente cache local). */
export function retirarChave(id: number | string, instrutorId: number | string): Chave | null {
  return updChave(id, {
    status: 'pega',
    instrutorId: Number(instrutorId),
    pegaEm: new Date().toISOString(),
  });
}

/**
 * Registra a retirada de uma chave chamando `POST /api/chaves/{id}/retirada`
 * com `instrutorId`, `operadorRecepcao` e `observacao`, com fallback offline seguro.
 */
export async function retirarChaveAsync(
  id: number | string,
  instrutorId: number | string,
  opcoes?: OpcoesMovimentacaoChave,
): Promise<Chave | null> {
  const chaveId = Number(id);
  const instId = Number(instrutorId);
  const operadorRecepcao = resolverOperadorRecepcao(opcoes?.operadorRecepcao);
  const observacao = normalizarObservacao(opcoes?.observacao);
  const chaveAntes = getChaveById(chaveId);
  const statusAnterior = chaveAntes?.status ? String(chaveAntes.status) : 'disponivel';

  try {
    const atualizada = await registrarRetiradaChaveApi(chaveId, {
      instrutorId: instId,
      operadorRecepcao,
      observacao,
    });
    if (atualizada && typeof atualizada.id === 'number') {
      return atualizarChaveNoCacheLocal(atualizada);
    }
    if (chaveAntes) {
      return atualizarChaveNoCacheLocal({
        ...chaveAntes,
        status: 'pega',
        instrutorId: instId,
        pegaEm: new Date().toISOString(),
      });
    }
    return null;
  } catch (err: unknown) {
    if (err instanceof ErroApi && !(err.status === 404 && EH_MODO_MOCK)) {
      throw err;
    }
    const local = retirarChave(chaveId, instId);
    if (local) {
      registrarHistoricoChaveLocal({
        chave: local,
        acao: 'RETIRADA',
        statusAnterior,
        statusNovo: 'pega',
        instrutorId: instId,
        operadorRecepcao,
        observacao,
      });
    }
    return local;
  }
}

/** Registra a devolucao de uma chave (somente cache local). */
export function devolverChaveApi(id: number | string): Chave | null {
  return updChave(id, { status: 'disponivel', instrutorId: null, pegaEm: null });
}

/**
 * Registra a devolucao de uma chave chamando `POST /api/chaves/{id}/devolucao`
 * com `operadorRecepcao` e `observacao`, com fallback offline seguro.
 */
export async function devolverChaveAsync(
  id: number | string,
  opcoes?: OpcoesMovimentacaoChave,
): Promise<Chave | null> {
  const chaveId = Number(id);
  const operadorRecepcao = resolverOperadorRecepcao(opcoes?.operadorRecepcao);
  const observacao = normalizarObservacao(opcoes?.observacao);
  const chaveAntes = getChaveById(chaveId);
  const statusAnterior = chaveAntes?.status ? String(chaveAntes.status) : 'pega';
  const instrutorAnteriorId = chaveAntes?.instrutorId ?? null;

  try {
    const atualizada = await registrarDevolucaoChaveApi(chaveId, {
      operadorRecepcao,
      observacao,
    });
    if (atualizada && typeof atualizada.id === 'number') {
      return atualizarChaveNoCacheLocal(atualizada);
    }
    if (chaveAntes) {
      return atualizarChaveNoCacheLocal({
        ...chaveAntes,
        status: 'disponivel',
        instrutorId: null,
        pegaEm: null,
      });
    }
    return null;
  } catch (err: unknown) {
    if (err instanceof ErroApi && !(err.status === 404 && EH_MODO_MOCK)) {
      throw err;
    }
    const local = devolverChaveApi(chaveId);
    if (local) {
      registrarHistoricoChaveLocal({
        chave: local,
        acao: 'DEVOLUCAO',
        statusAnterior,
        statusNovo: 'disponivel',
        instrutorId: instrutorAnteriorId,
        operadorRecepcao,
        observacao,
      });
    }
    return local;
  }
}

// ---------------------------------------------------------------------------
// CRUD — Solicitacoes
// ---------------------------------------------------------------------------

export function addSolic(d: NovaSolicitacao): Solicitacao {
  const item: Solicitacao = {
    ...d,
    id: nextId(CACHE.solicitacoes),
    status: d.status || 'pendente',
    unidadeId: d.unidadeId ?? unidadePadrao(),
  };
  CACHE.solicitacoes.push(item);
  persist('solicitacoes');
  return item;
}

export function updSolic(id: number | string, d: Atualizar<Solicitacao>): Solicitacao | null {
  const idx = CACHE.solicitacoes.findIndex((s) => String(s.id) === String(id));
  if (idx < 0) return null;
  CACHE.solicitacoes[idx] = { ...CACHE.solicitacoes[idx], ...d };
  persist('solicitacoes');
  return { ...CACHE.solicitacoes[idx] };
}

export async function updSolicAsync(id: number | string, d: Atualizar<Solicitacao>): Promise<Solicitacao | null> {
  return updSolic(id, d);
}

// ---------------------------------------------------------------------------
// CRUD — Notificacoes
// ---------------------------------------------------------------------------

/**
 * Cria uma notificacao, normalizando os nomes de campo aceitos pelo legado
 * (`msg`/`mensagem`, `paraPerfil`/`para`, `paraId`/`paraUsuarioId`).
 */
export function addNotif(
  d: Partial<Notificacao> & {
    msg?: string;
    texto?: string;
    title?: string;
    para?: string;
    paraUsuarioId?: number | null;
  },
): Notificacao {
  const item: Notificacao = {
    id: nextId(CACHE.notificacoes),
    tipo: d.tipo || 'info',
    titulo: d.titulo || d.title || '',
    msg: d.msg || d.texto || '',
    mensagem: d.mensagem || '',
    paraPerfil: lowerPerfil(d.paraPerfil || d.para || ''),
    paraId: d.paraId ?? d.paraUsuarioId ?? null,
    unidadeId: d.unidadeId ?? null,
    lida: false,
    criadaEm: new Date().toISOString(),
  };

  CACHE.notificacoes.push(item);
  persist('notificacoes');
  return item;
}

export async function addNotifAsync(d: Parameters<typeof addNotif>[0]): Promise<Notificacao> {
  return addNotif(d);
}

export function countNaoLidas(perfil: Perfil | string, unidadeId?: number | string | null): number {
  return getNotifsPara(perfil, unidadeId).filter((n) => !n.lida).length;
}

export function marcarTodasLidas(perfil: Perfil | string, unidadeId?: number | string | null): void {
  getNotifsPara(perfil, unidadeId).forEach((n) => {
    n.lida = true;
  });
  persist('notificacoes');
}

// ---------------------------------------------------------------------------
// Override manual de status de sala
// ---------------------------------------------------------------------------

export interface OverrideSala {
  status: StatusManualSala;
  motivo: string;
  por: string;
  criadaEm: string | null;
}

/** Override manual ativo para uma sala, ou `null`. */
export function getOverride(salaId: number | string, unidadeId?: number | string | null): OverrideSala | null {
  const sala = getSalaById(salaId);
  if (!sala || !sala.statusManual) return null;

  if (unidadeId && sala.unidadeId && String(sala.unidadeId) !== String(unidadeId)) return null;

  return {
    status: sala.statusManual,
    motivo: sala.motivoManual || '',
    por: sala.manualPor || '',
    criadaEm: sala.manualCriadaEm || null,
  };
}

/** Define (ou limpa, quando `status` e nulo) o override manual da sala. */
export function setOverride(
  salaId: number | string,
  unidadeId: number | string | null | undefined,
  status: StatusManualSala | null,
  motivo?: string,
  por?: string,
): Sala | null {
  return updSala(salaId, {
    statusManual: status,
    motivoManual: status ? motivo || '' : '',
    manualPor: status ? por || '' : '',
    manualCriadaEm: status ? new Date().toISOString().slice(0, 19) : null,
    unidadeId: unidadeId ? Number(unidadeId) : undefined,
  });
}

// ---------------------------------------------------------------------------
// Sessao / tema (re-exportados de ./theme para preservar a superficie global)
// ---------------------------------------------------------------------------

export { clearSessao, getSessao, getTema, initTema, setSessao, toggleTema } from './theme';
export type { Sessao };

// ---------------------------------------------------------------------------
// Inicializacao
// ---------------------------------------------------------------------------

/**
 * Carrega todos os dados.
 *
 * Apos popular o cache local, sincroniza com o servidor central, que passa a
 * ser a fonte da verdade — assim, alteracoes feitas no mobile aparecem no web.
 */
export async function loadAllData(force = false): Promise<CacheDados> {
  if (!CACHE.loaded || force) {
    loadCache();
    CACHE.loaded = true;
  }

  if (force) {
    await sincronizarServidor();
  } else {
    void sincronizarServidor();
  }

  return CACHE;
}

/** Alias historico de {@link loadAllData}. */
export async function initDados(force = false): Promise<CacheDados> {
  await loadAllData(force);
  console.log(
    '%c<svg width="1em" height="1em">OK</svg> core/storage.ts — dados carregados',
    'color:#10b981;font-weight:bold',
  );
  return CACHE;
}

/** Marca o cache como carregado sem sincronizar (uso em testes). */
export function resetCache(): void {
  CACHE.loaded = false;
  CACHE.loadingPromise = null;
  CACHE._remocoes = {};
}

/** Reexporta o tipo de sessao usado pelos módulos de pagina. */
export type SessaoUsuario = Sessao;

/** Tipos auxiliares reexportados para convenience das paginas. */
export type { NovaChave, NovaNotificacao, NovaSolicitacao, NovoSala, NovoTurma, NovoUnidade, NovoUsuario };
