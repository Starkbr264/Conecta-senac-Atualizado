import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ErroApi } from '../../core/api';
import { SincronizacaoPendenteError } from '../../core/storage';

const mocks = vi.hoisted(() => ({
  addSolicAsync: vi.fn(),
  toast: vi.fn(),
}));

vi.mock('../../core/storage', async () => {
  const atual = await vi.importActual<typeof import('../../core/storage')>('../../core/storage');
  return {
    ...atual,
    addSolicAsync: mocks.addSolicAsync,
    getSalaById: vi.fn(() => ({ id: 1, turnos: ['Matutino'] })),
    unidadePadrao: vi.fn(() => 1),
  };
});

vi.mock('../../core/ui', async () => {
  const atual = await vi.importActual<typeof import('../../core/ui')>('../../core/ui');
  return { ...atual, toast: mocks.toast, modalFechar: vi.fn() };
});

vi.mock('../../core/temporal', async () => {
  const atual = await vi.importActual<typeof import('../../core/temporal')>('../../core/temporal');
  return {
    ...atual,
    hojeTemporalISO: vi.fn(() => '2026-12-01'),
    temConfiguracaoTemporal: vi.fn(() => true),
  };
});

describe('enviarSolic e feedback de criação', () => {
  beforeEach(() => {
    mocks.addSolicAsync.mockReset();
    mocks.toast.mockReset();

    const elements = new Map<string, Record<string, unknown>>([
      ['slSalaId', { value: '1' }],
      ['slMotivo', { value: 'teste' }],
      ['slHoraIni', { value: '' }],
      ['slHoraFim', { value: '' }],
      ['slTurma', { value: '' }],
      ['slData', { value: '2026-12-20' }],
      ['slTurnoErro', { style: {} }],
    ]);
    Object.assign(globalThis, {
      document: {
        getElementById: (id: string) => elements.get(id) ?? null,
        querySelectorAll: () => [{ dataset: { v: 'Matutino' } }],
      },
    });
  });

  it('não apresenta pendência quando a criação é rejeitada com 403', async () => {
    mocks.addSolicAsync.mockRejectedValue(new ErroApi('proibido', 403));
    const { enviarSolic } = await import('./instrutor');

    await enviarSolic();

    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação rejeitada pelo servidor. Verifique suas permissões e tente novamente.',
      'erro',
    );
  });

  it('mantém feedback de pendência quando addSolicAsync sinaliza sincronização futura', async () => {
    mocks.addSolicAsync.mockRejectedValue(new SincronizacaoPendenteError());
    const { enviarSolic } = await import('./instrutor');

    await enviarSolic();

    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação mantida localmente, aguardando sincronização.',
      'aviso',
    );
  });

  it('mantém a confirmação quando a criação é aceita pelo servidor', async () => {
    mocks.addSolicAsync.mockResolvedValue({ id: 10 });
    const { enviarSolic } = await import('./instrutor');

    await enviarSolic();

    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação enviada e confirmada pelo servidor.',
      'ok',
    );
  });
});
