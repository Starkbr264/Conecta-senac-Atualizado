import { beforeEach, describe, expect, it, vi } from 'vitest';

function preparaLocalStorage(): Map<string, string> {
  const values = new Map<string, string>();
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: {
      getItem: (key: string) => values.get(key) ?? null,
      setItem: (key: string, value: string) => void values.set(key, String(value)),
      removeItem: (key: string) => values.delete(key),
    },
  });
  return values;
}

describe('fila de leituras (web) - imutabilidade de lotes', () => {
  let sincronizarMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    preparaLocalStorage();
    vi.resetModules();
    sincronizarMock = vi.fn();
  });

  async function carregarStorage(notifs: any[]) {
    vi.doMock('./api', () => ({
      buscarDados: vi.fn().mockResolvedValue({
        usuarios: [], unidades: [], salas: [], turmas: [], reservas: [],
        chaves: [], notificacoes: notifs, solicitacoes: [],
      }),
      buscarUnidadesPublicas: vi.fn(),
      cancelarSolicitacao: vi.fn(),
      ErroApi: class extends Error { status = 500; },
      extrairUsuarioLogin: vi.fn(),
      login: vi.fn(),
      obterToken: vi.fn(() => 'token-a'),
      responderSolicitacao: vi.fn(),
      salvarToken: vi.fn(),
      sincronizar: sincronizarMock,
    }));
    vi.doMock('./theme', () => ({
      clearSessao: vi.fn(),
      getSessao: vi.fn(() => ({ id: 10, nome: 'A', email: 'a@edu.df.senac.br', senha: '', perfil: 'coordenador', unidadeId: 1 })),
      getTema: vi.fn(),
      initTema: vi.fn(),
      setSessao: vi.fn(),
      toggleTema: vi.fn(),
    }));
    const storage = await import('./storage');
    let counter = 0;
    const ids = ['op-123', 'op-124'];
    storage.setOperacaoIdGenerator(() => ids[counter++] ?? `op-${counter}`);
    await storage.sincronizarServidor();
    return storage;
  }

  it('dois lotes independentes e imutaveis (op-123/op-124)', async () => {
    const storage = await carregarStorage([
      { id: 25, tipo: 'info', titulo: 't25', msg: 'm25', paraPerfil: 'coordenador', paraId: null, unidadeId: 1, lida: false, criadaEm: '2026-01-01T00:00:00Z', podeMarcarComoLida: true },
      { id: 26, tipo: 'info', titulo: 't26', msg: 'm26', paraPerfil: 'coordenador', paraId: null, unidadeId: 1, lida: false, criadaEm: '2026-01-02T00:00:00Z', podeMarcarComoLida: false },
    ]);

    // 1. marcar 25 -> op-123 (26 nao pode ser marcada ainda)
    storage.marcarTodasLidas('coordenador', 1);
    await new Promise((r) => setTimeout(r, 50));
    const fila1 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila1).toHaveLength(1);
    expect(fila1[0].operacaoId).toBe('op-123');
    expect(fila1[0].ids).toEqual([25]);

    // 2. timeout no envio de op-123
    sincronizarMock.mockRejectedValueOnce(new Error('timeout'));
    await storage.sincronizarServidor();
    const fila2 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila2).toHaveLength(1);
    expect(fila2[0].operacaoId).toBe('op-123');
    expect(fila2[0].ids).toEqual([25]);

    // 3. habilitar 26 e marcar -> op-124
    const cache = (storage as any).CACHE;
    const n26 = cache.notificacoes.find((n: any) => n.id === 26);
    n26.podeMarcarComoLida = true;
    n26.lida = false;
    storage.marcarTodasLidas('coordenador', 1);
    await new Promise((r) => setTimeout(r, 50));
    const fila3 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila3).toHaveLength(2);
    expect(fila3[0].operacaoId).toBe('op-123');
    expect(fila3[0].ids).toEqual([25]);
    expect(fila3[1].operacaoId).toBe('op-124');
    expect(fila3[1].ids).toEqual([26]);

    // 4. reenviar op-123 (capturar payload)
    let payload123: any = null;
    sincronizarMock.mockImplementation(async (payload: any) => {
      if (payload.operacaoId === 'op-123') {
        payload123 = payload;
        return { ok: true };
      }
      return { ok: false };
    });
    await storage.sincronizarServidor();
    expect(payload123.leituras).toEqual([{ notificacaoId: 25 }]);
    const fila4 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila4).toHaveLength(1);
    expect(fila4[0].operacaoId).toBe('op-124');

    // 5. confirmar op-124
    let payload124: any = null;
    sincronizarMock.mockImplementation(async (payload: any) => {
      if (payload.operacaoId === 'op-124') {
        payload124 = payload;
        return { ok: true };
      }
      return { ok: false };
    });
    await storage.sincronizarServidor();
    expect(payload124.leituras).toEqual([{ notificacaoId: 26 }]);
    const fila5 = localStorage.getItem('@sn_leituras_pendentes_v1:u10');
    expect(fila5 === null || JSON.parse(fila5).length === 0).toBe(true);
  });

  it('lote preserva operacaoId e ids apos timeout e confirmacao', async () => {
    const storage = await carregarStorage([
      { id: 25, tipo: 'info', titulo: 't25', msg: 'm25', paraPerfil: 'coordenador', paraId: null, unidadeId: 1, lida: false, criadaEm: '2026-01-01T00:00:00Z', podeMarcarComoLida: true },
    ]);
    storage.marcarTodasLidas('coordenador', 1);
    await new Promise((r) => setTimeout(r, 50));
    const fila1 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila1).toHaveLength(1);
    expect(fila1[0].operacaoId).toBe('op-123');
    expect(fila1[0].ids).toEqual([25]);

    sincronizarMock.mockRejectedValueOnce(new Error('timeout'));
    await storage.sincronizarServidor();
    const fila2 = JSON.parse(localStorage.getItem('@sn_leituras_pendentes_v1:u10')!);
    expect(fila2).toHaveLength(1);
    expect(fila2[0].operacaoId).toBe('op-123');
    expect(fila2[0].ids).toEqual([25]);

    sincronizarMock.mockResolvedValueOnce({ ok: true });
    await storage.sincronizarServidor();
    const fila3 = localStorage.getItem('@sn_leituras_pendentes_v1:u10');
    expect(fila3 === null || JSON.parse(fila3).length === 0).toBe(true);
  });
});