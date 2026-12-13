import { beforeEach, describe, expect, it, vi } from 'vitest';

const initialSolicitacao = {
  id: 9001,
  salaId: 1,
  instrutorId: 2,
  unidadeId: 1,
  data: '2026-12-20',
  turnos: ['Matutino'],
  status: 'pendente',
  criadaEm: '2026-11-21T10:00:00Z',
};

const initialReserva = {
  id: 7001,
  salaId: 1,
  turmaId: null,
  turno: 'Matutino',
  diasSemana: ['seg'],
  dataInicio: '2026-12-20',
  dataFim: '2026-12-20',
  horaInicio: '08:00',
  horaFim: '12:00',
  unidadeId: 1,
  status: 'ATIVA',
  avulsa: true,
};

const cacheCom = (solicitacoes: unknown[]) => ({
  usuarios: [], unidades: [], salas: [], turmas: [], reservas: [], chaves: [], notificacoes: [], solicitacoes,
});

const bancoCompleto = (id = 1) => ({
  usuarios: [{ id }],
  unidades: [{ id }],
  salas: [{ id }],
  turmas: [{ id }],
  reservas: [{ id }],
  chaves: [{ id }],
  notificacoes: [{ id }],
  solicitacoes: [{ ...initialSolicitacao, id }],
});

function preparaLocalStorage(): void {
  const values = new Map<string, string>();
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => void values.set(key, String(value)),
      removeItem: (key: string) => void values.delete(key),
    },
  });
}

class TestErroApi extends Error {
  readonly status: number;

  constructor(mensagem: string, status = 500) {
    super(mensagem);
    this.status = status;
  }
}

async function importaStorage(
  buscarDados: ReturnType<typeof vi.fn>,
  sincronizar = vi.fn().mockResolvedValue({}),
  sessao = { id: 10, nome: 'Fixture', email: 'fixture@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 },
) {
  vi.resetModules();
  vi.doMock('./api', () => ({
    buscarDados,
    buscarUnidadesPublicas: vi.fn(),
    cancelarSolicitacao: vi.fn(),
    ErroApi: TestErroApi,
    extrairUsuarioLogin: vi.fn(),
    login: vi.fn(),
    obterToken: vi.fn(() => 'fixture-token'),
    responderSolicitacao: vi.fn(),
    salvarToken: vi.fn(),
    sincronizar,
  }));
  vi.doMock('./theme', () => ({
    clearSessao: vi.fn(),
    getSessao: vi.fn(() => sessao),
    getTema: vi.fn(),
    initTema: vi.fn(),
    setSessao: vi.fn(),
    toggleTema: vi.fn(),
  }));
  return import('./storage');
}

function semearSolicitacoes(storage: Awaited<ReturnType<typeof importaStorage>>, solicitacoes = [initialSolicitacao]): void {
  localStorage.setItem(
    storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
    JSON.stringify(solicitacoes),
  );
  storage.loadCache();
}

function semearReservas(storage: Awaited<ReturnType<typeof importaStorage>>, reservas = [initialReserva]): void {
  localStorage.setItem(
    storage.cacheKeyForIdentity('reservas', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
    JSON.stringify(reservas),
  );
  storage.loadCache();
}

describe('storage e sincronizacao de solicitacoes', () => {
  beforeEach(() => {
    preparaLocalStorage();
  });

  it('remove criação rejeitada definitivamente do cache e mantém a rejeição na fila', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    storage.loadCache();

    await expect(storage.addSolicAsync({
      salaId: 1,
      instrutorId: 2,
      unidadeId: 1,
      data: '2026-12-20',
      turnos: ['Matutino'],
      motivo: 'teste',
    } as never)).rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics()).toHaveLength(0);
    const fila = JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]');
    expect(fila[0].estado).toBe('rejeitada');
    expect(fila[0].operacaoId).toBe(fila[0].payload.operacaoId);
  });

  it('mantém criação pendente no cache e na fila durante falha temporária', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new Error('offline'));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    storage.loadCache();

    await expect(storage.addSolicAsync({
      salaId: 1,
      instrutorId: 2,
      unidadeId: 1,
      data: '2026-12-20',
      turnos: ['Matutino'],
      motivo: 'teste',
    } as never)).rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    expect(storage.getSolics()).toHaveLength(1);
    expect(JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]'))
      .toHaveLength(1);
  });

  it('mantém a reserva ausente após exclusão confirmada', async () => {
    const sincronizar = vi.fn().mockResolvedValue({});
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage);

    await storage.delReservaAsync(7001);

    expect(storage.getReservas().find((reserva) => reserva.id === 7001)).toBeUndefined();
    expect(JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]')).toHaveLength(0);
  });

  it.each([403, 409, 422])('restaura a reserva após rejeição definitiva %s', async (status) => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi(`rejeição ${status}`, status));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage);

    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status });

    expect(storage.getReservas().find((reserva) => reserva.id === 7001))
      .toEqual(initialReserva);
    const cachePersistido = JSON.parse(localStorage.getItem(
      storage.cacheKeyForIdentity('reservas', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
    ) ?? '[]');
    expect(cachePersistido).toEqual([initialReserva]);
    const fila = JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]');
    expect(fila[0]).toMatchObject({
      estado: 'rejeitada',
      operacaoId: fila[0].payload.operacaoId,
      rollback: { colecao: 'reservas', id: '7001', anterior: initialReserva },
    });
    expect(fila[0].payload).not.toHaveProperty('rollback');
  });

  it.each([
    ['rede', new Error('offline')],
    ['408', new TestErroApi('timeout', 408)],
    ['429', new TestErroApi('limite', 429)],
    ['500', new TestErroApi('servidor', 500)],
  ])('mantém exclusão otimista pendente em falha temporária (%s)', async (_nome, erro) => {
    const sincronizar = vi.fn().mockRejectedValue(erro);
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage);

    await expect(storage.delReservaAsync(7001))
      .rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    expect(storage.getReservas().find((reserva) => reserva.id === 7001)).toBeUndefined();
    expect(JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]')[0])
      .not.toHaveProperty('estado', 'rejeitada');
  });

  it('restaura somente a reserva rejeitada', async () => {
    const outraReserva = { ...initialReserva, id: 7002, salaId: 2 };
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('proibido', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage, [initialReserva, outraReserva]);

    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status: 403 });

    expect(storage.getReservas()).toEqual([initialReserva, outraReserva]);
  });

  it('preserva o rollback de exclusão depois de recarregar o módulo', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('proibido', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage);

    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status: 403 });
    expect(JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]')[0].rollback).toBeTruthy();

    const storageDepoisDoReload = await importaStorage(
      vi.fn().mockResolvedValue(bancoCompleto()),
      vi.fn().mockResolvedValue({}),
    );
    storageDepoisDoReload.loadCache();

    expect(storageDepoisDoReload.getReservas()).toEqual([initialReserva]);
  });

  it('não duplica a reserva ao reprocessar uma rejeição já registrada', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('proibido', 403));
    const banco = bancoCompleto();
    banco.reservas = [initialReserva];
    const storage = await importaStorage(vi.fn().mockResolvedValue(banco), sincronizar);
    semearReservas(storage);

    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status: 403 });
    await storage.sincronizarServidor();

    expect(sincronizar).toHaveBeenCalledTimes(1);
    expect(storage.getReservas()).toEqual([initialReserva]);
  });

  it('não restaura a reserva rejeitada no cache de outro usuário', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('proibido', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearReservas(storage);

    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status: 403 });
    const outroUsuario = await importaStorage(
      vi.fn().mockResolvedValue(bancoCompleto()),
      vi.fn().mockResolvedValue({}),
      { id: 20, nome: 'Outro usuário', email: 'outro@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 },
    );
    outroUsuario.loadCache();

    expect(outroUsuario.getReservas()).toEqual([]);
  });

  it('mantém a recusa confirmada quando a exclusão da reserva é rejeitada', async () => {
    const sincronizar = vi.fn()
      .mockResolvedValueOnce({})
      .mockRejectedValueOnce(new TestErroApi('proibido', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);
    semearReservas(storage);

    await storage.updSolicAsync(9001, { status: 'recusada' });
    await expect(storage.delReservaAsync(7001)).rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics().find((solicitacao) => solicitacao.id === 9001)?.status)
      .toBe('recusada');
    expect(storage.getReservas()).toEqual([initialReserva]);
  });

  it('classifica 401 como rejeição definitiva e não como pendência', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('sessão expirada', 401));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: 'não reenviar' }))
      .rejects.toMatchObject({ status: 401 });

    const fila = JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]');
    expect(fila).toHaveLength(1);
    expect(fila[0]).toMatchObject({
      estado: 'rejeitada',
      operacaoId: fila[0].payload.operacaoId,
      erro: { status: 401 },
    });
    expect(storage.getSolics().find((item) => item.id === 9001)?.motivo).toBeUndefined();
  });

  it('não reenvia operação 401 rejeitada após novo login', async () => {
    const primeiraSincronizacao = vi.fn().mockRejectedValue(new TestErroApi('sessão expirada', 401));
    const storage = await importaStorage(
      vi.fn().mockResolvedValue(bancoCompleto()),
      primeiraSincronizacao,
    );
    semearSolicitacoes(storage);
    await expect(storage.updSolicAsync(9001, { motivo: 'não reenviar' }))
      .rejects.toMatchObject({ status: 401 });

    const segundaSincronizacao = vi.fn().mockResolvedValue({});
    const storageDepoisDoLogin = await importaStorage(
      vi.fn().mockResolvedValue(bancoCompleto()),
      segundaSincronizacao,
      { id: 20, nome: 'Novo usuário', email: 'novo@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 },
    );
    storageDepoisDoLogin.loadCache();
    await storageDepoisDoLogin.sincronizarServidor();

    expect(primeiraSincronizacao).toHaveBeenCalledTimes(1);
    expect(segundaSincronizacao).not.toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem(storageDepoisDoLogin.K.syncPendentes) ?? '[]')[0].estado)
      .toBe('rejeitada');
  });

  it.each([408, 429, 500])('mantém HTTP %s retentável', async (status) => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi(`falha ${status}`, status));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: `retentar ${status}` }))
      .rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    expect(JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]')[0])
      .not.toHaveProperty('estado', 'rejeitada');
  });

  it('restaura o cache após rejeição definitiva de atualização de Solicitação', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    localStorage.setItem(
      storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([initialSolicitacao]),
    );
    storage.loadCache();

    await expect(storage.updSolicAsync(9001, { status: 'aprovada' })).rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics().find((item) => item.id === 9001)?.status).toBe('pendente');
  });

  it('reaplica atualização posterior pendente após rejeitar a primeira', async () => {
    const primeira = vi.fn()
      .mockRejectedValueOnce(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), primeira);
    localStorage.setItem(
      storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([initialSolicitacao]),
    );
    storage.loadCache();

    const p1 = storage.updSolicAsync(9001, { status: 'aprovada' });
    const p2 = storage.updSolicAsync(9001, { resposta: 'segunda tentativa' });
    await expect(p1).rejects.toMatchObject({ status: 403 });
    await expect(p2).rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics().find((item) => item.id === 9001)).toMatchObject({
      status: 'pendente',
      resposta: 'segunda tentativa',
    });
  });

  it('não sobrescreve mutação posterior já aplicada ao cache', async () => {
    const sincronizar = vi.fn()
      .mockRejectedValueOnce(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    localStorage.setItem(
      storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([initialSolicitacao]),
    );
    storage.loadCache();

    const p1 = storage.updSolicAsync(9001, { status: 'aprovada' });
    const projetada = storage.CACHE.solicitacoes.find((item) => item.id === 9001);
    if (!projetada) throw new Error('Solicitação de teste não carregada');
    projetada.resposta = 'confirmada depois';
    await expect(p1).rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics().find((item) => item.id === 9001)).toMatchObject({
      status: 'aprovada',
      resposta: 'confirmada depois',
    });
  });

  it('restaura o cache após rejeição definitiva com conflito 409', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('conflito', 409));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: 'alteração conflitante' }))
      .rejects.toMatchObject({ status: 409 });

    expect(storage.getSolics().find((item) => item.id === 9001)?.motivo)
      .toBeUndefined();
  });

  it('mantém a projeção otimista durante falha temporária de rede', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new Error('offline'));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: 'alteração offline' }))
      .rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    expect(storage.getSolics().find((item) => item.id === 9001)?.motivo)
      .toBe('alteração offline');
  });

  it('mantém a projeção otimista durante timeout', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new Error('timeout'));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { resposta: 'aguardando servidor' }))
      .rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    expect(storage.getSolics().find((item) => item.id === 9001)?.resposta)
      .toBe('aguardando servidor');
  });

  it('preserva o operacaoId da mutação enquanto ela permanece pendente', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new Error('offline'));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: 'operação identificada' }))
      .rejects.toBeInstanceOf(storage.SincronizacaoPendenteError);

    const fila = JSON.parse(localStorage.getItem(storage.K.syncPendentes) ?? '[]') as Array<{
      operacaoId: string;
      payload: { operacaoId?: string };
    }>;
    expect(fila).toHaveLength(1);
    expect(fila[0].operacaoId).toBe(fila[0].payload.operacaoId);
  });

  it('não altera outra Solicitação durante rollback', async () => {
    const outra = { ...initialSolicitacao, id: 9002, motivo: 'inalterada' };
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage, [initialSolicitacao, outra]);

    await expect(storage.updSolicAsync(9001, { motivo: 'rejeitada' }))
      .rejects.toMatchObject({ status: 403 });

    expect(storage.getSolics().find((item) => item.id === 9002)?.motivo)
      .toBe('inalterada');
  });

  it('persiste o estado restaurado após recarregar o cache', async () => {
    const sincronizar = vi.fn().mockRejectedValue(new TestErroApi('forbidden', 403));
    const storage = await importaStorage(vi.fn().mockResolvedValue(bancoCompleto()), sincronizar);
    semearSolicitacoes(storage);

    await expect(storage.updSolicAsync(9001, { motivo: 'não persistir' }))
      .rejects.toMatchObject({ status: 403 });
    storage.loadCache();

    expect(storage.getSolics().find((item) => item.id === 9001)?.motivo)
      .toBeUndefined();
  });

  it('descarta GET antigo apos mutacao confirmada e preserva o cache atualizado', async () => {
    let liberarGetAntigo!: (dados: unknown) => void;
    let leituras = 0;
    const getAntigo = new Promise<unknown>((resolve) => { liberarGetAntigo = resolve; });
    const buscarDados = vi.fn().mockImplementation(() => {
      leituras += 1;
      if (leituras === 1) return getAntigo;
      return Promise.resolve(cacheCom([{ ...initialSolicitacao, status: 'aprovada' }]));
    });
    const storage = await importaStorage(buscarDados);
    localStorage.setItem(
      storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([initialSolicitacao]),
    );
    storage.loadCache();

    const leituraPendente = storage.sincronizarServidor();
    await Promise.resolve();
    expect(buscarDados).toHaveBeenCalledTimes(1);

    await storage.updSolicAsync(9001, { status: 'aprovada' });
    expect(storage.getSolics().find((item) => item.id === 9001)?.status).toBe('aprovada');

    liberarGetAntigo(cacheCom([{ ...initialSolicitacao, status: 'pendente' }]));
    await leituraPendente;

    expect(buscarDados).toHaveBeenCalledTimes(2);
    expect(storage.getSolics().find((item) => item.id === 9001)?.status).toBe('aprovada');
  });

  it('preserva exatamente o cache quando o GET falha', async () => {
    const buscarDados = vi.fn().mockRejectedValue(new Error('offline'));
    const storage = await importaStorage(buscarDados);
    localStorage.setItem(
      storage.cacheKeyForIdentity('solicitacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([initialSolicitacao]),
    );
    storage.loadCache();
    const antes = storage.getSolics();

    await storage.sincronizarServidor();

    expect(storage.getSolics()).toEqual(antes);
  });

  it('limpa flag de erro quando sincronizacao conclui com sucesso', async () => {
    const buscarDados = vi.fn().mockResolvedValue(cacheCom([]));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    await storage.sincronizarServidor();

    expect(storage.ultimaSincronizacaoFalhou()).toBe(false);
  });

  it('define flag de erro quando sincronizacao falha (offline)', async () => {
    const buscarDados = vi.fn().mockRejectedValue(new Error('offline'));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    await storage.sincronizarServidor();

    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);
  });

  it('limpa flag de erro no inicio de nova tentativa', async () => {
    const buscarDados = vi.fn()
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(cacheCom([]));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    // Primeira tentativa falha
    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);

    // Segunda tentativa: flag limpa no inicio, sync sucede
    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(false);
  });

  it('deduplica chamadas concorrentes de sincronizarServidor no storage', async () => {
    let liberar!: (dados: unknown) => void;
    const buscarDados = vi.fn().mockImplementation(() => new Promise((resolve) => { liberar = resolve; }));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    const primeira = storage.sincronizarServidor();
    const segunda = storage.sincronizarServidor();
    expect(primeira).toBe(segunda);
    expect(buscarDados).toHaveBeenCalledTimes(1);

    liberar(cacheCom([]));
    await Promise.all([primeira, segunda]);
  });

  it('aceita resposta completa e arrays vazios, limpando a flag de falha', async () => {
    const buscarDados = vi.fn()
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(bancoCompleto(77));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);

    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(false);
    expect(storage.CACHE.salas[0]?.id).toBe(77);

    const vazio = {
      usuarios: [], unidades: [], salas: [], turmas: [], reservas: [],
      chaves: [], notificacoes: [], solicitacoes: [],
    };
    buscarDados.mockResolvedValueOnce(vazio);
    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(false);
    expect(storage.CACHE.salas).toEqual([]);
  });

  it.each(['usuarios', 'unidades', 'salas', 'turmas', 'reservas', 'chaves', 'notificacoes', 'solicitacoes'] as const)(
    'recusa resposta sem a coleção obrigatória %s sem persistência parcial',
    async (ausente) => {
      const buscarDados = vi.fn().mockResolvedValue(bancoCompleto(200));
      const storage = await importaStorage(buscarDados);
      for (const colecao of [
        'usuarios', 'unidades', 'salas', 'turmas', 'reservas',
        'chaves', 'notificacoes', 'solicitacoes',
      ] as const) {
        localStorage.setItem(
          storage.cacheKeyForIdentity(colecao, { id: 10, unidadeId: 1, perfil: 'coordenador' }),
          JSON.stringify([{ id: 100 }]),
        );
      }
      storage.loadCache();
      const resposta = bancoCompleto(200) as Record<string, unknown>;
      delete resposta[ausente];
      buscarDados.mockResolvedValueOnce(resposta);

      await storage.sincronizarServidor();

      expect(storage.ultimaSincronizacaoFalhou()).toBe(true);
      expect(Object.values(storage.CACHE).some((valor) => Array.isArray(valor)
        && valor[0] && typeof valor[0] === 'object'
        && (valor[0] as { id?: number }).id === 200)).toBe(false);
      expect(storage.CACHE.salas[0]?.id).toBe(100);
    },
  );

  it.each([
    ['null', null],
    ['objeto', {}],
    ['string', 'invalido'],
    ['numero', 42],
  ] as const)('recusa coleção com tipo incorreto (%s)', async (_nome, valor) => {
    const buscarDados = vi.fn();
    const storage = await importaStorage(buscarDados);
    const resposta = bancoCompleto(300) as Record<string, unknown>;
    resposta.salas = valor;
    buscarDados.mockResolvedValue(resposta);

    await storage.sincronizarServidor();

    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);
    expect(storage.CACHE.salas).toEqual([]);
  });

  it('recupera integralmente após resposta parcial e não mantém falha antiga', async () => {
    const parcial = bancoCompleto(400) as Record<string, unknown>;
    delete parcial.reservas;
    const buscarDados = vi.fn().mockResolvedValueOnce(parcial).mockResolvedValueOnce(bancoCompleto(401));
    const storage = await importaStorage(buscarDados);
    storage.loadCache();

    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);
    expect(storage.CACHE.salas).toEqual([]);

    await storage.sincronizarServidor();
    expect(storage.ultimaSincronizacaoFalhou()).toBe(false);
    expect(storage.CACHE.salas[0]?.id).toBe(401);
    expect(storage.CACHE.reservas[0]?.id).toBe(401);
  });

  it('recusa registro sem identificador e preserva o snapshot anterior', async () => {
    const buscarDados = vi.fn();
    const storage = await importaStorage(buscarDados);
    localStorage.setItem(
      storage.cacheKeyForIdentity('salas', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify([{ id: 91 }]),
    );
    storage.loadCache();
    const resposta = bancoCompleto(500) as Record<string, unknown>;
    resposta.salas = [{ unidadeId: 1 }];
    buscarDados.mockResolvedValue(resposta);

    await storage.sincronizarServidor();

    expect(storage.ultimaSincronizacaoFalhou()).toBe(true);
    expect(storage.CACHE.salas[0]?.id).toBe(91);
  });
});
