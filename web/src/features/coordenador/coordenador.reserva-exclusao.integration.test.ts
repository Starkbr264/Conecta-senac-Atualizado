import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ErroApi } from '../../core/api';
import { SincronizacaoPendenteError } from '../../core/storage';

const mocks = vi.hoisted(() => ({
  updSolicAsync: vi.fn(),
  delReservaAsync: vi.fn(),
  toast: vi.fn(),
  reserva: { id: 100, avulsa: true, solicId: 717, unidadeId: 1 },
}));

vi.mock('../../core/storage', async () => {
  const atual = await vi.importActual<typeof import('../../core/storage')>('../../core/storage');
  return {
    ...atual,
    updSolicAsync: mocks.updSolicAsync,
    delReservaAsync: mocks.delReservaAsync,
    getReservaById: vi.fn(() => mocks.reserva),
    getReservas: vi.fn(() => []),
  };
});

vi.mock('../../core/ui', async () => {
  const atual = await vi.importActual<typeof import('../../core/ui')>('../../core/ui');
  return { ...atual, toast: mocks.toast };
});

describe('exclusão de reserva vinculada a Solicitação', () => {
  beforeEach(() => {
    mocks.updSolicAsync.mockReset();
    mocks.delReservaAsync.mockReset().mockResolvedValue(undefined);
    mocks.toast.mockReset();
    mocks.reserva = { id: 100, avulsa: true, solicId: 717, unidadeId: 1 };
    Object.assign(globalThis, {
      confirm: () => true,
      document: {
        visibilityState: 'visible',
        getElementById: (id: string) => {
          if (id === 'countResCoord') return { textContent: '' };
          if (id === 'tbReservas') return { innerHTML: '' };
          return null;
        },
        querySelectorAll: () => [],
      },
    });
  });

  it('não exclui a reserva quando a recusa é rejeitada definitivamente', async () => {
    let rejeitar!: (erro: Error) => void;
    const recusa = new Promise<never>((_, reject) => {
      rejeitar = reject;
    });
    recusa.catch(() => undefined);
    mocks.updSolicAsync.mockReturnValue(recusa);

    const { excluirReserva } = await import('./coordenador');
    const exclusao = excluirReserva(100);
    await Promise.resolve();
    expect(mocks.delReservaAsync).not.toHaveBeenCalled();

    rejeitar(new ErroApi('proibido', 403));
    await exclusao;

    expect(mocks.delReservaAsync).not.toHaveBeenCalled();
    expect(mocks.toast).toHaveBeenCalledWith(
      'A Solicitação foi recusada pelo servidor. A reserva não foi excluída.',
      'erro',
    );
  });

  it('preserva o tratamento específico de conflito 409', async () => {
    mocks.updSolicAsync.mockRejectedValue(new ErroApi('conflito de reserva', 409));
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(mocks.delReservaAsync).not.toHaveBeenCalled();
    expect(mocks.toast).toHaveBeenCalledWith(
      'A Solicitação foi recusada pelo servidor. A reserva não foi excluída. Motivo: conflito de reserva',
      'erro',
    );
  });

  it('não exclui a reserva enquanto a recusa permanece pendente', async () => {
    mocks.updSolicAsync.mockRejectedValue(new SincronizacaoPendenteError());
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(mocks.delReservaAsync).not.toHaveBeenCalled();
    expect(mocks.toast).toHaveBeenCalledWith(
      'A recusa da Solicitação aguarda sincronização. A reserva não foi excluída.',
      'aviso',
    );
  });

  it('aguarda a recusa confirmada antes de iniciar a exclusão', async () => {
    const ordem: string[] = [];
    mocks.updSolicAsync.mockImplementation(async () => {
      ordem.push('recusa');
      return { id: 717 };
    });
    mocks.delReservaAsync.mockImplementation(async () => {
      ordem.push('exclusao');
    });
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(ordem).toEqual(['recusa', 'exclusao']);
    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação recusada e reserva excluída.',
      'aviso',
    );
  });

  it('informa quando a recusa confirma mas a exclusão fica pendente', async () => {
    mocks.updSolicAsync.mockResolvedValue({ id: 717 });
    mocks.delReservaAsync.mockRejectedValue(new SincronizacaoPendenteError());
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação recusada, mas a exclusão da reserva aguarda sincronização.',
      'aviso',
    );
  });

  it('informa quando a recusa confirma mas o servidor rejeita a exclusão', async () => {
    mocks.updSolicAsync.mockResolvedValue({ id: 717 });
    mocks.delReservaAsync.mockRejectedValue(new ErroApi('sem autorização', 403));
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(mocks.toast).toHaveBeenCalledWith(
      'Solicitação recusada, mas o servidor rejeitou a exclusão da reserva.',
      'erro',
    );
  });

  it('mantém exclusão normal quando a reserva não possui Solicitação', async () => {
    mocks.reserva = { id: 100, avulsa: false, solicId: 0, unidadeId: 1 };
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);

    expect(mocks.updSolicAsync).not.toHaveBeenCalled();
    expect(mocks.delReservaAsync).toHaveBeenCalledWith(100);
    expect(mocks.toast).toHaveBeenCalledWith('Reserva excluída.', 'aviso');
  });

  it('mantém segurança em tentativas repetidas de exclusão vinculada', async () => {
    mocks.updSolicAsync.mockRejectedValue(new ErroApi('proibido', 403));
    const { excluirReserva } = await import('./coordenador');

    await excluirReserva(100);
    await excluirReserva(100);

    expect(mocks.updSolicAsync).toHaveBeenCalledTimes(2);
    expect(mocks.delReservaAsync).not.toHaveBeenCalled();
    expect(mocks.toast).not.toHaveBeenCalledWith('Solicitação recusada e reserva excluída.', 'aviso');
  });
});
