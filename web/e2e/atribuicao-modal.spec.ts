import { expect, test, type Page } from '@playwright/test';

/**
 * Modal de atribuição de turmas: bloqueio nativo durante o salvamento,
 * restauração após sucesso/erro, isolamento de pendências por usuário e
 * preservação da fila de sincronização.
 *
 * Ambiente isolado: TODAS as chamadas `/api/**` são interceptadas no browser
 * (nenhuma infra/Supabase é escrita). Sessão fixture: coordenador id 99,
 * unidade 1; instrutor id 2.
 */

type Colecoes = {
  usuarios: unknown[];
  unidades: unknown[];
  salas: unknown[];
  turmas: unknown[];
  reservas: unknown[];
  chaves: unknown[];
  notificacoes: unknown[];
  solicitacoes: unknown[];
};

type OpFila = {
  operacaoId: string;
  userId?: number;
  unidadeId?: number;
  criadaEm?: string;
  estado?: string;
  payload: { alteracoes: { turmas: Array<{ id: number; instrutorId?: number | null }> } };
};

const BANCO: Colecoes = {
  usuarios: [
    { id: 99, nome: 'Coordenador Fixture', email: 'coord@example.test', senha: 'x', perfil: 'coordenador', unidadeId: 1 },
    { id: 2, nome: 'Instrutor Fixture', email: 'inst@example.test', senha: 'x', perfil: 'instrutor', unidadeId: 1 },
    { id: 7, nome: 'Outro Instrutor', email: 'outro@example.test', senha: 'x', perfil: 'instrutor', unidadeId: 1 },
  ],
  unidades: [{ id: 1, nome: 'Unidade fixture', cep: '70000-000', cidade: 'Brasilia', endereco: 'Fixture' }],
  salas: [],
  turmas: [
    { id: 7001, nome: 'Turma Aberta', curso: 'Curso A', turno: 'Matutino', unidadeId: 1 },
    { id: 7002, nome: 'Turma Encerrada', curso: 'Curso B', turno: 'Matutino', unidadeId: 1, dataFim: '2020-01-01' },
    { id: 7003, nome: 'Turma Alheia', curso: 'Curso C', turno: 'Matutino', unidadeId: 1, instrutorId: 7 },
    { id: 7004, nome: 'Turma Legada', curso: 'Curso D', turno: 'Matutino', unidadeId: 1 },
    { id: 8001, nome: 'Turma Outra Unidade', curso: 'Curso E', turno: 'Matutino', unidadeId: 2 },
  ],
  reservas: [],
  chaves: [],
  notificacoes: [],
  solicitacoes: [],
};

const CONFIG_TEMPORAL = {
  timezone: 'America/Sao_Paulo',
  agora: new Date().toISOString(),
  turnos: {
    matutino: { inicio: '06:00', fim: '12:00' },
    vespertino: { inicio: '12:00', fim: '18:00' },
    noturno: { inicio: '18:00', fim: '23:00' },
  },
};

type ModoSinc = 'ok' | 'rejeitar400' | 'falhaRede' | 'pendurar';

interface ApiTeste {
  /** Número de GETs `/api/dados` (evidência de reconciliação). */
  dataReads: () => number;
  /** Número de POSTs `/api/sinc`. */
  sinc: () => number;
  /** Libera o POST pendurado (modo `pendurar`). */
  liberarSinc: () => void;
}

async function prepararPagina(page: Page, modo: ModoSinc): Promise<ApiTeste> {
  await page.addInitScript(() => {
    localStorage.setItem('conecta_token', 'fixture-token');
    localStorage.setItem('sn_v6_sessao', JSON.stringify({
      id: 99,
      nome: 'Coordenador Fixture',
      email: 'fixture@example.test',
      senha: '',
      perfil: 'coordenador',
      unidadeId: 1,
    }));
  });

  const estado = { dataReads: 0, sinc: 0 };
  let liberar: () => void = () => {};
  const pendura = new Promise<void>((resolve) => {
    liberar = resolve;
  });

  await page.route('**/api/**', async (route) => {
    const requisicao = route.request();
    const url = new URL(requisicao.url());

    if (requisicao.method() === 'POST' && url.pathname === '/api/sinc') {
      estado.sinc += 1;
      if (modo === 'pendurar') {
        await pendura;
        await route.fulfill({ status: 200, contentType: 'application/json', body: '{}' });
        return;
      }
      if (modo === 'rejeitar400') {
        await route.fulfill({
          status: 400,
          contentType: 'application/json',
          body: JSON.stringify({ erro: 'Recusa fixture do servidor' }),
        });
        return;
      }
      if (modo === 'falhaRede') {
        await route.abort('failed');
        return;
      }
      await route.fulfill({ status: 200, contentType: 'application/json', body: '{}' });
      return;
    }

    if (requisicao.method() !== 'GET') {
      // Nenhum outro POST é esperado; resposta vazia evita quebra acidental.
      await route.fulfill({ status: 200, contentType: 'application/json', body: '{}' });
      return;
    }

    if (url.pathname === '/api/dados') {
      estado.dataReads += 1;
      await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(BANCO) });
      return;
    }
    if (url.pathname === '/api/solicitacoes/configuracao-temporal') {
      await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(CONFIG_TEMPORAL) });
      return;
    }
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify([]) });
  });

  return { dataReads: () => estado.dataReads, sinc: () => estado.sinc, liberarSinc: () => liberar() };
}

async function abrirModalAtribuicao(page: Page): Promise<void> {
  await page.goto('/coordenador.html', { waitUntil: 'networkidle' });
  await page.click('#nav-instrutores');
  await page.click('[data-action="abrirAtrib"][data-arg="2"]');
  await expect(page.locator('#modalAtrib')).toBeVisible();
  await expect(page.locator('#mATurmas input[value="7001"]')).toBeVisible();
}

async function marcarTurmaAberta(page: Page): Promise<void> {
  await page.locator('#mATurmas input[value="7001"]').check();
  await expect(page.locator('#mAConfirmar')).toBeEnabled();
}

function lerFila(page: Page): Promise<OpFila[]> {
  return page.evaluate(() => JSON.parse(localStorage.getItem('sn_v6_sync_pendentes') ?? '[]') as OpFila[]);
}

function toast(page: Page, trecho: string) {
  return page.locator('#toasts .toast').filter({ hasText: trecho }).last();
}

async function controlesDesabilitados(page: Page): Promise<void> {
  await expect(page.locator('#mATurmas input[type="checkbox"]:enabled')).toHaveCount(0);
  await expect(page.locator('#mABusca')).toBeDisabled();
  await expect(page.locator('#mAEncerradas')).toBeDisabled();
  await expect(page.locator('#mAConfirmar')).toBeDisabled();
  await expect(page.locator('#mATurmas')).toHaveClass(/is-saving/);
}

async function controlesRestaurados(page: Page): Promise<void> {
  await expect(page.locator('#mABusca')).toBeEnabled();
  await expect(page.locator('#mAEncerradas')).toBeEnabled();
  await expect(page.locator('#mATurmas')).not.toHaveClass(/is-saving/);
}

test.describe('bloqueio e isolamento do modal de atribuicao', () => {
  test('bloqueia mouse e teclado durante o salvamento e restaura apos sucesso', async ({ page }) => {
    const api = await prepararPagina(page, 'pendurar');
    await abrirModalAtribuicao(page);
    await marcarTurmaAberta(page);

    await page.click('#mAConfirmar');
    await expect.poll(api.sinc).toBe(1);
    await expect(page.locator('#mASumario')).toHaveText('Salvando alterações…');
    await controlesDesabilitados(page);

    // Mouse: cliques forcados nao alteram os controles bloqueados.
    await page.locator('#mABusca').click({ force: true });
    await page.locator('#mATurmas input[value="7001"]').click({ force: true });
    await expect(page.locator('#mATurmas input[value="7001"]')).toBeChecked();

    // Teclado: foco e digitacao nao alcancam a lista nem a busca.
    const focos = await page.evaluate(() => {
      const ids = ['mABusca', 'mAEncerradas'];
      const resultados: Record<string, boolean> = {};
      for (const id of ids) {
        const el = document.getElementById(id) as HTMLInputElement | null;
        el?.focus();
        resultados[id] = document.activeElement === el;
      }
      const cb = document.querySelector<HTMLInputElement>('#mATurmas input[type="checkbox"]');
      cb?.focus();
      resultados['checkbox'] = document.activeElement === cb;
      return resultados;
    });
    expect(focos).toEqual({ mABusca: false, mAEncerradas: false, checkbox: false });
    await page.keyboard.type('Turma');
    await expect(page.locator('#mABusca')).toHaveValue('');

    // Conclusao do POST: sucesso confirmado fecha o modal e restaura tudo.
    api.liberarSinc();
    await expect(page.locator('#modalAtrib')).toBeHidden();
    await expect(toast(page, 'Atribuição atualizada')).toBeVisible();
    await controlesRestaurados(page);

    // Lista re-renderizada: encerradas continuam desabilitadas apos salvar.
    await page.click('[data-action="abrirAtrib"][data-arg="2"]');
    await expect(page.locator('#modalAtrib')).toBeVisible();
    await controlesRestaurados(page);
    await expect(page.locator('#mATurmas input[value="7001"]')).toBeEnabled();
    await page.locator('#mAEncerradas').check();
    await expect(page.locator('#mATurmas input[value="7002"]')).toBeVisible();
    await expect(page.locator('#mATurmas input[value="7002"]')).toBeDisabled();
    await expect(page.locator('#mATurmas input[value="7001"]')).toBeEnabled();
  });

  test('apresenta rejeicao 4xx como recusa, reconcilia e preserva a fila', async ({ page }) => {
    const api = await prepararPagina(page, 'rejeitar400');
    await abrirModalAtribuicao(page);
    await marcarTurmaAberta(page);
    const leiturasAntes = api.dataReads();

    await page.click('#mAConfirmar');
    await expect.poll(api.sinc).toBe(1);
    await expect(toast(page, 'recusada(s) pelo servidor')).toBeVisible();
    await expect(toast(page, 'recusada(s) pelo servidor')).not.toContainText('pendente(s) de sincronização');
    await expect(api.dataReads()).toBeGreaterThan(leiturasAntes); // reconciliação via GET /api/dados

    // Modal permanece aberto e os controles são restaurados.
    await expect(page.locator('#modalAtrib')).toBeVisible();
    await controlesRestaurados(page);

    // A operação rejeitada continua na fila, marcada — nunca descartada.
    const fila = await lerFila(page);
    expect(fila).toHaveLength(1);
    expect(fila[0]?.estado).toBe('rejeitada');
    expect(fila[0]?.payload.alteracoes.turmas[0]?.id).toBe(7001);

    // Reconciliação aplicou o estado do servidor (turma sem instrutor).
    await expect(page.locator('#mASumario')).toHaveText('Nenhuma alteração.');
    await expect(page.locator('#mATurmas input[value="7001"]')).not.toBeChecked();
  });

  test('apresenta falha de rede como pendencia e mantem a fila intacta', async ({ page }) => {
    const api = await prepararPagina(page, 'falhaRede');
    await abrirModalAtribuicao(page);
    await marcarTurmaAberta(page);

    await page.click('#mAConfirmar');
    await expect.poll(api.sinc).toBe(1);
    await expect(toast(page, 'pendente(s) de sincronização')).toBeVisible();
    await expect(toast(page, 'pendente(s) de sincronização')).not.toContainText('recusada');
    await expect(page.locator('#mASumario')).toContainText('Pendente de sincronização: Turma Aberta');

    // Modal aberto, controles restaurados, cache otimista preservado.
    await expect(page.locator('#modalAtrib')).toBeVisible();
    await controlesRestaurados(page);
    await expect(page.locator('#mATurmas input[value="7001"]')).toBeChecked();

    // Operação pendente (sem estado) permanece na fila para reenvio.
    const fila = await lerFila(page);
    expect(fila).toHaveLength(1);
    expect(fila[0]?.estado).toBeUndefined();
    expect(fila[0]?.userId).toBe(99);
    expect(fila[0]?.payload.alteracoes.turmas[0]?.id).toBe(7001);
  });

  test('exibe no resumo apenas pendencias do usuario e da unidade autenticados', async ({ page }) => {
    const api = await prepararPagina(page, 'ok');
    await page.goto('/coordenador.html', { waitUntil: 'networkidle' });

    // Fila semeada APÓS o carregamento (leitura é feita na abertura do modal).
    const seeds: OpFila[] = [
      {
        operacaoId: 'op-propria',
        userId: 99,
        unidadeId: 1,
        criadaEm: '2026-12-01T00:00:00.000Z',
        payload: { alteracoes: { turmas: [{ id: 7001, instrutorId: 2 }] } },
      },
      {
        operacaoId: 'op-outro-usuario',
        userId: 7,
        unidadeId: 1,
        criadaEm: '2026-12-01T00:00:00.000Z',
        payload: { alteracoes: { turmas: [{ id: 7003 }] } },
      },
      {
        operacaoId: 'op-outra-unidade',
        userId: 99,
        unidadeId: 2,
        criadaEm: '2026-12-01T00:00:00.000Z',
        payload: { alteracoes: { turmas: [{ id: 8001 }] } },
      },
      {
        operacaoId: 'op-rejeitada',
        userId: 99,
        unidadeId: 1,
        criadaEm: '2026-12-01T00:00:00.000Z',
        estado: 'rejeitada',
        payload: { alteracoes: { turmas: [{ id: 7002 }] } },
      },
      {
        // Legada sem identidade verificável (sem userId/criadaEm).
        operacaoId: 'op-legada',
        payload: { alteracoes: { turmas: [{ id: 7004 }] } },
      },
    ];
    await page.evaluate((ops) => {
      localStorage.setItem('sn_v6_sync_pendentes', JSON.stringify(ops));
    }, seeds);

    await page.click('#nav-instrutores');
    await page.click('[data-action="abrirAtrib"][data-arg="2"]');
    await expect(page.locator('#modalAtrib')).toBeVisible();

    const resumo = await page.locator('#mASumario').innerText();
    expect(resumo).toContain('Pendente de sincronização: Turma Aberta');
    expect(resumo).not.toContain('Turma Alheia');
    expect(resumo).not.toContain('Turma Encerrada');
    expect(resumo).not.toContain('Turma Legada');
    expect(resumo).not.toContain('Turma Outra Unidade');

    // Nada foi alterado: operações de terceiros/legadas permanecem intactas.
    expect(await lerFila(page)).toEqual(seeds);
    expect(api.sinc()).toBe(0);
  });

  test('fechar o modal durante o salvamento nao deixa estado inconsistente', async ({ page }) => {
    const api = await prepararPagina(page, 'pendurar');
    await abrirModalAtribuicao(page);
    await marcarTurmaAberta(page);

    await page.click('#mAConfirmar');
    await expect.poll(api.sinc).toBe(1);
    await controlesDesabilitados(page);

    // Usuário fecha o modal (botão Cancelar/X) enquanto o POST está em voo.
    await page.locator('#modalAtrib .modal-close').click();
    await expect(page.locator('#modalAtrib')).toBeHidden();

    api.liberarSinc();
    await expect(toast(page, 'Atribuição atualizada')).toBeVisible();
    await expect(page.locator('#modalAtrib')).toBeHidden();

    // Ao reabrir: sem resíduo de bloqueio e encerradas seguem desabilitadas.
    await page.click('[data-action="abrirAtrib"][data-arg="2"]');
    await expect(page.locator('#modalAtrib')).toBeVisible();
    await controlesRestaurados(page);
    await expect(page.locator('#mATurmas input[value="7001"]')).toBeEnabled();
    await expect(page.locator('#mAConfirmar')).toBeDisabled(); // sem mudanças pendentes
    await page.locator('#mAEncerradas').check();
    await expect(page.locator('#mATurmas input[value="7002"]')).toBeDisabled();
  });
});
