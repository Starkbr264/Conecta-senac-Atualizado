import { describe, expect, it } from 'vitest';
import {
  classificarResultadosAtrib,
  filtrarPendentesAtrib,
  resultadoDaAtualizacao,
  type ResultadoAtrib,
} from './coordenador';
import { SincronizacaoPendenteError } from '../../core/storage';
import { ErroApi } from '../../core/api';
import type { Turma } from '../../types';

/** Turmas da unidade 1 consideradas pelo filtro do modal. */
const IDS_DA_UNIDADE = new Set([7001, 7002, 7003, 7004]);

const turmaFixture: Turma = {
  id: 7001,
  nome: 'Turma Aberta',
  curso: 'Curso A',
  turno: 'Matutino',
  unidadeId: 1,
};

function opDe(
  userId: number | undefined,
  turmas: number[],
  extra: Record<string, unknown> = {},
): Record<string, unknown> {
  return {
    operacaoId: `op-${userId ?? 'legada'}-${turmas.join('-')}`,
    ...(userId === undefined ? {} : { userId }),
    unidadeId: 1,
    criadaEm: '2026-12-01T00:00:00.000Z',
    payload: { alteracoes: { turmas: turmas.map((id) => ({ id, instrutorId: 2 })) } },
    ...extra,
  };
}

describe('filtrarPendentesAtrib', () => {
  it('inclui turmas da unidade com operação pendente do usuário autenticado', () => {
    const resultado = filtrarPendentesAtrib([opDe(99, [7001])], IDS_DA_UNIDADE, 99);
    expect([...resultado]).toEqual([7001]);
  });

  it('ignora operações de outros usuários e mantém as do usuário atual', () => {
    const lista = [opDe(7, [7003]), opDe(99, [7001])];
    const resultado = filtrarPendentesAtrib(lista, IDS_DA_UNIDADE, 99);
    expect([...resultado]).toEqual([7001]);
  });

  it('ignora turmas de outra unidade mesmo quando do usuário atual', () => {
    const resultado = filtrarPendentesAtrib([opDe(99, [7001, 8001])], IDS_DA_UNIDADE, 99);
    expect([...resultado]).toEqual([7001]);
  });

  it('ignora operações rejeitadas (4xx) registradas na fila', () => {
    const rejeitada = opDe(99, [7001], { estado: 'rejeitada' });
    expect(filtrarPendentesAtrib([rejeitada], IDS_DA_UNIDADE, 99).size).toBe(0);
  });

  it('ignora operações legadas sem identidade verificável', () => {
    const legada = {
      operacaoId: 'op-antiga',
      payload: { alteracoes: { turmas: [{ id: 7004 }] } },
    };
    expect(filtrarPendentesAtrib([legada], IDS_DA_UNIDADE, 99).size).toBe(0);
  });

  it('não exibe pendências sem sessão identificável ou com id não numérico', () => {
    const lista = [opDe(99, [7001])];
    expect(filtrarPendentesAtrib(lista, IDS_DA_UNIDADE, undefined).size).toBe(0);
    expect(filtrarPendentesAtrib(lista, IDS_DA_UNIDADE, '99' as unknown as number).size).toBe(0);
    expect(filtrarPendentesAtrib(lista, IDS_DA_UNIDADE, Number.NaN).size).toBe(0);
  });

  it('devolve conjunto vazio para entrada que não é lista de operações', () => {
    for (const invalida of [null, 'fila', 42, { ops: [] }]) {
      expect(filtrarPendentesAtrib(invalida, IDS_DA_UNIDADE, 99).size).toBe(0);
    }
  });

  it('deduplica a mesma turma presente em várias operações', () => {
    const resultado = filtrarPendentesAtrib([opDe(99, [7001]), opDe(99, [7001])], IDS_DA_UNIDADE, 99);
    expect([...resultado]).toEqual([7001]);
  });

  it('não modifica a lista de entrada nem as operações de terceiros', () => {
    const lista = [opDe(7, [7003]), opDe(99, [7001])];
    const antes = JSON.stringify(lista);
    filtrarPendentesAtrib(lista, IDS_DA_UNIDADE, 99);
    expect(JSON.stringify(lista)).toBe(antes);
  });
});

describe('resultadoDaAtualizacao', () => {
  it('trata null como falha local — nunca como sucesso nem como rejeição', () => {
    const resultado = resultadoDaAtualizacao(null, 7001, 'atribuída');
    expect(resultado.ok).toBe(false);
    expect(resultado.id).toBe(7001);
    expect(resultado.tipo).toBe('atribuída');
    expect(resultado.erro).toBeInstanceOf(Error);
    expect((resultado.erro as Error).message).toContain('não localizada');
  });

  it('confirma sucesso somente quando a turma foi localizada e aceita', () => {
    expect(resultadoDaAtualizacao(turmaFixture, 7001, 'atribuída')).toEqual({
      ok: true,
      id: 7001,
      tipo: 'atribuída',
    });
  });
});

describe('classificarResultadosAtrib', () => {
  const pendente: ResultadoAtrib = {
    ok: false,
    id: 7001,
    tipo: 'atribuída',
    erro: new SincronizacaoPendenteError(),
  };
  const rejeitada: ResultadoAtrib = {
    ok: false,
    id: 7002,
    tipo: 'atribuída',
    erro: new ErroApi('Recusado pelo servidor', 400),
  };
  const local: ResultadoAtrib = resultadoDaAtualizacao(null, 7003, 'removida');
  const concluida: ResultadoAtrib = { ok: true, id: 7004, tipo: 'atribuída' };

  it('separa os quatro desfechos e reconcilia apenas rejeições 4xx', () => {
    const resumo = classificarResultadosAtrib([concluida, pendente, rejeitada, local]);
    expect(resumo.concluidas).toBe(1);
    expect(resumo.falhas).toHaveLength(3);
    expect(resumo.pendentes).toBe(1);
    expect(resumo.rejeitadas).toBe(1);
    expect(resumo.locais).toBe(1);
    expect(resumo.idsRejeitados).toEqual([7002]);
  });

  it('não classifica falha local (null) como rejeição nem envia para reconciliação', () => {
    const resumo = classificarResultadosAtrib([local]);
    expect(resumo.rejeitadas).toBe(0);
    expect(resumo.locais).toBe(1);
    expect(resumo.idsRejeitados).toEqual([]);
  });

  it('mantém pendências fora da reconciliação com o servidor', () => {
    const resumo = classificarResultadosAtrib([pendente]);
    expect(resumo.pendentes).toBe(1);
    expect(resumo.rejeitadas).toBe(0);
    expect(resumo.idsRejeitados).toEqual([]);
  });

  it('conta somente sucessos como concluídas', () => {
    const resumo = classificarResultadosAtrib([concluida, { ...concluida, id: 7002 }]);
    expect(resumo.concluidas).toBe(2);
    expect(resumo.falhas).toHaveLength(0);
    expect(resumo.idsRejeitados).toEqual([]);
  });
});
