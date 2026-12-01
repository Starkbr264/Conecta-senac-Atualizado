import { beforeEach, describe, expect, it, vi } from 'vitest';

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

async function importaStorage(
  buscarDados: ReturnType<typeof vi.fn>,
  sincronizar: ReturnType<typeof vi.fn>,
) {
  vi.resetModules();
  vi.doMock('./api', () => ({
    buscarDados,
    buscarUnidadesPublicas: vi.fn(),
    cancelarSolicitacao: vi.fn(),
    ErroApi: class extends Error { status = 500; },
    extrairUsuarioLogin: vi.fn(),
    login: vi.fn(),
    obterToken: vi.fn(() => 'fixture-token'),
    responderSolicitacao: vi.fn(),
    salvarToken: vi.fn(),
    sincronizar,
  }));
  vi.doMock('./theme', () => ({
    clearSessao: vi.fn(),
    getSessao: vi.fn(() => ({ id: 10, nome: 'Fixture', email: 'fixture@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 })),
    getTema: vi.fn(),
    initTema: vi.fn(),
    setSessao: vi.fn(),
    toggleTema: vi.fn(),
  }));
  return import('./storage');
}

const TURMA_FIXTURE = { id: 7001, nome: 'Turma Aberta', curso: 'Curso A', turno: 'Matutino', unidadeId: 1 };

async function preparaStorage() {
  const buscarDados = vi.fn();
  const sincronizar = vi.fn().mockResolvedValue({});
  const storage = await importaStorage(buscarDados, sincronizar);
  localStorage.setItem(
    storage.cacheKeyForIdentity('turmas', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
    JSON.stringify([TURMA_FIXTURE]),
  );
  storage.loadCache();
  return { storage, buscarDados, sincronizar };
}

describe('updTurmaAsync com registro inexistente no cache', () => {
  beforeEach(() => {
    preparaLocalStorage();
  });

  it('retorna null sem enviar nada ao servidor e sem tocar na fila', async () => {
    const { storage, sincronizar } = await preparaStorage();
    const filaSeed = [
      {
        operacaoId: 'op-seed',
        userId: 10,
        unidadeId: 1,
        criadaEm: '2026-12-01T00:00:00.000Z',
        payload: { alteracoes: { turmas: [{ id: 7001 }] } },
      },
    ];
    localStorage.setItem('sn_v6_sync_pendentes', JSON.stringify(filaSeed));

    const resultado = await storage.updTurmaAsync(9999, { instrutorId: 2 });

    expect(resultado).toBeNull();
    expect(sincronizar).not.toHaveBeenCalled();
    expect(JSON.parse(localStorage.getItem('sn_v6_sync_pendentes') ?? 'null')).toEqual(filaSeed);
    expect(storage.CACHE.turmas).toHaveLength(1);
    expect(storage.CACHE.turmas[0]?.id).toBe(7001);
    expect(storage.CACHE.turmas[0]?.instrutorId).toBeUndefined();
  });

  it('atualiza, envia e remove da fila quando a turma existe (controle positivo)', async () => {
    const { storage, sincronizar } = await preparaStorage();

    const resultado = await storage.updTurmaAsync(7001, { instrutorId: 2 });

    expect(resultado).not.toBeNull();
    expect(resultado?.id).toBe(7001);
    expect(resultado?.instrutorId).toBe(2);
    expect(storage.CACHE.turmas[0]?.instrutorId).toBe(2);
    expect(sincronizar).toHaveBeenCalledTimes(1);
    expect(JSON.parse(localStorage.getItem('sn_v6_sync_pendentes') ?? '[]')).toEqual([]);
  });
});
