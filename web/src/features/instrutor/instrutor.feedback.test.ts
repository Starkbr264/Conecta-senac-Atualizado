import { describe, expect, it } from 'vitest';
import { ErroApi } from '../../core/api';
import { SincronizacaoPendenteError } from '../../core/storage';
import { feedbackErroCriacaoSolicitacao } from './instrutor';

describe('feedback da criação de Solicitação', () => {
  it('identifica 403 como rejeição definitiva', () => {
    expect(feedbackErroCriacaoSolicitacao(new ErroApi('proibido', 403))).toEqual({
      mensagem: 'Solicitação rejeitada pelo servidor. Verifique suas permissões e tente novamente.',
      tipo: 'erro',
    });
  });

  it('identifica outros status definitivos sem informar pendência', () => {
    const feedback = feedbackErroCriacaoSolicitacao(new ErroApi('dados inválidos', 422));

    expect(feedback.tipo).toBe('erro');
    expect(feedback.mensagem).toBe('Solicitação rejeitada pelo servidor. Revise os dados e tente novamente.');
  });

  it('mantém 409 fora da mensagem genérica', () => {
    expect(feedbackErroCriacaoSolicitacao(new ErroApi('conflito', 409))).toEqual({
      mensagem: 'conflito',
      tipo: 'erro',
    });
  });

  it('informa encerramento de sessão para 401', () => {
    expect(feedbackErroCriacaoSolicitacao(new ErroApi('sessão expirada', 401))).toEqual({
      mensagem: 'Sua sessão expirou. Faça login novamente.',
      tipo: 'erro',
    });
  });

  it('mantém pendência para SincronizacaoPendenteError', () => {
    expect(feedbackErroCriacaoSolicitacao(new SincronizacaoPendenteError())).toEqual({
      mensagem: 'Solicitação mantida localmente, aguardando sincronização.',
      tipo: 'aviso',
    });
  });

  it('não chama erro técnico genérico de pendência', () => {
    expect(feedbackErroCriacaoSolicitacao(new Error('falha inesperada'))).toEqual({
      mensagem: 'Não foi possível enviar a Solicitação. Tente novamente.',
      tipo: 'erro',
    });
  });
});
