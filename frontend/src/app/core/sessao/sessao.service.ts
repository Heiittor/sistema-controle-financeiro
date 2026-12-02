import { computed, Injectable, signal } from '@angular/core';
import type { PedidoTransferencia } from '../../features/transferencias/transferencia.models';

const CHAVE = 'sessao';

interface SessaoArmazenada {
  token: string;
  // Instante absoluto de vencimento, em milissegundos.
  expiraEm: number;
  transferenciaPendente?: PedidoTransferencia;
}

@Injectable({ providedIn: 'root' })
export class SessaoService {
  // A memória é a fonte principal; o sessionStorage só faz a sessão sobreviver ao F5.
  private readonly sessao = signal(SessaoService.lerArmazenada());
  private readonly expirada = signal(false);

  readonly autenticado = computed(() => this.sessao() !== null);
  // true quando a sessão acabou sem o usuário pedir (vencimento ou 401). A tela de login mostra o aviso.
  readonly sessaoExpirada = this.expirada.asReadonly();

  constructor() {
    // Uma sessão restaurada do F5 pode já estar vencida: token() descarta nesse caso.
    this.token();
  }

  // expiraEmSegundos vem da resposta do login. Não decodificamos o JWT.
  iniciar(token: string, expiraEmSegundos: number): void {
    const nova = { token, expiraEm: Date.now() + expiraEmSegundos * 1000 };
    this.sessao.set(nova);
    this.expirada.set(false);
    try {
      sessionStorage.setItem(CHAVE, JSON.stringify(nova));
    } catch {
      // Armazenamento bloqueado: a sessão continua válida só na memória desta página.
    }
  }

  // Devolve o token válido, ou null (sem sessão ou vencido).
  token(): string | null {
    const atual = this.sessao();
    if (atual === null) {
      return null;
    }
    if (Date.now() >= atual.expiraEm) {
      this.expirar();
      return null;
    }
    return atual.token;
  }

  transferenciaPendente(): PedidoTransferencia | null {
    return this.token() ? this.sessao()?.transferenciaPendente ?? null : null;
  }

  // Sessão e pedido são gravados juntos. Logout e novo login descartam ambos.
  guardarTransferencia(pedido: PedidoTransferencia | null): boolean {
    const atual = this.sessao();
    if (!atual || !this.token()) return false;
    const atualizada = { ...atual, transferenciaPendente: pedido ?? undefined };
    try {
      sessionStorage.setItem(CHAVE, JSON.stringify(atualizada));
      this.sessao.set(atualizada);
      return true;
    } catch {
      return false;
    }
  }

  // Logout pedido pelo usuário: apaga tudo, sem aviso de expiração.
  encerrar(): void {
    this.sessao.set(null);
    try {
      sessionStorage.removeItem(CHAVE);
    } catch {
      // Nada a fazer: já limpamos a memória.
    }
  }

  // Sessão invalidada sem ação do usuário. Devolve true só se havia sessão para invalidar,
  // então quem chama sabe se deve redirecionar (e não redireciona duas vezes).
  expirar(): boolean {
    const havia = this.sessao() !== null;
    this.encerrar();
    if (havia) {
      this.expirada.set(true);
    }
    return havia;
  }

  private static lerArmazenada(): SessaoArmazenada | null {
    try {
      const bruto = sessionStorage.getItem(CHAVE);
      if (bruto === null) {
        return null;
      }
      const dado: unknown = JSON.parse(bruto);
      if (typeof dado === 'object' && dado !== null) {
        const d = dado as Record<string, unknown>;
        if (typeof d['token'] === 'string' && typeof d['expiraEm'] === 'number') {
          const pedido = d['transferenciaPendente'] as PedidoTransferencia | undefined;
          const dados = pedido?.dados;
          const valido =
            typeof pedido?.chave === 'string' &&
            dados &&
            typeof dados.contaOrigemId === 'number' &&
            typeof dados.contaDestinoId === 'number' &&
            typeof dados.descricao === 'string' &&
            typeof dados.valor === 'number' &&
            typeof dados.data === 'string';
          return {
            token: d['token'],
            expiraEm: d['expiraEm'],
            transferenciaPendente: valido ? pedido : undefined,
          };
        }
      }
    } catch {
      // Armazenamento indisponível ou conteúdo corrompido: tratamos como "sem sessão".
    }
    return null;
  }
}
