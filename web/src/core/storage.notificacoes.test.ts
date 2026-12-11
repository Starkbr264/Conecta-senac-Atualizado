import { describe, expect, it, vi } from 'vitest';

function prepararStorage() {
  const values = new Map<string, string>();
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => values.set(key, value),
      removeItem: (key: string) => values.delete(key),
    },
  });
  return values;
}

describe('marcarTodasLidas', () => {
  it('sincroniza somente pessoais proprias e preserva coletivas e terceiros', async () => {
    const values = prepararStorage();
    const sincronizar = vi.fn().mockResolvedValue({});
    vi.resetModules();
    vi.doMock('./api', () => ({
      buscarDados: vi.fn().mockResolvedValue({
        usuarios: [], unidades: [], salas: [], turmas: [], reservas: [],
        chaves: [], notificacoes: [], solicitacoes: [],
      }),
      buscarUnidadesPublicas: vi.fn(),
      cancelarSolicitacao: vi.fn(),
      ErroApi: class extends Error { status = 500; },
      extrairUsuarioLogin: vi.fn(),
      login: vi.fn(),
      obterToken: vi.fn(() => 'token'),
      responderSolicitacao: vi.fn(),
      salvarToken: vi.fn(),
      sincronizar,
    }));
    vi.doMock('./theme', () => ({
      clearSessao: vi.fn(),
      getSessao: vi.fn(() => ({ id: 10, nome: 'Atual', email: 'atual@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 })),
      getTema: vi.fn(),
      initTema: vi.fn(),
      setSessao: vi.fn(),
      toggleTema: vi.fn(),
    }));
    const storage = await import('./storage');
    const notificacoes = [
      { id: 1, tipo: 'info', titulo: 'Propria', msg: 'A', paraPerfil: 'instrutor', paraId: 10, unidadeId: 1, lida: false, criadaEm: '2026-01-01T00:00:00Z' },
      { id: 2, tipo: 'info', titulo: 'Coletiva', msg: 'B', paraPerfil: 'coordenador', paraId: null, unidadeId: 1, lida: false, criadaEm: '2026-01-01T00:00:00Z' },
      { id: 3, tipo: 'info', titulo: 'Terceiro', msg: 'C', paraPerfil: 'coordenador', paraId: 11, unidadeId: 1, lida: false, criadaEm: '2026-01-01T00:00:00Z' },
    ];
    values.set(
      storage.cacheKeyForIdentity('notificacoes', { id: 10, unidadeId: 1, perfil: 'coordenador' }),
      JSON.stringify(notificacoes),
    );

    storage.loadCache();
    storage.marcarTodasLidas('coordenador', 1);
    await Promise.resolve();
    await Promise.resolve();

    expect(storage.CACHE.notificacoes.map((n) => [n.id, n.lida])).toEqual([
      [1, true],
      [2, false],
      [3, false],
    ]);
    expect(storage.countNaoLidas('coordenador', 1)).toBe(1);
    expect(sincronizar).toHaveBeenCalledTimes(1);
    const payload = sincronizar.mock.calls[0]?.[0];
    expect(payload.alteracoes.notificacoes).toHaveLength(1);
    expect(payload.alteracoes.notificacoes[0]).toMatchObject({ id: 1, lida: true });
  });
});
