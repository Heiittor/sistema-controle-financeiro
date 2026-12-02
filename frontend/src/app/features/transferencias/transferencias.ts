import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  FormGroupDirective,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { mensagemDeErro } from '../../core/api/mensagem-erro';
import { SessaoService } from '../../core/sessao/sessao.service';
import { formatarData, hojeNegocio } from '../../shared/datas/datas';
import { tratarErroDeEnvio } from '../../shared/forms/erros-do-servidor';
import { converterValor, validarValor } from '../../shared/forms/valor';
import { MoedaPipe } from '../../shared/pipes/moeda-pipe';
import { Conta } from '../contas/conta.models';
import { ContasService } from '../contas/contas.service';
import { LogoBanco } from '../contas/logo-banco';
import { Transferencia, TransferenciaHistorico } from './transferencia.models';
import { Pagina } from '../../core/api/pagina';
import { TransferenciasService } from './transferencias.service';

const RESULTADO_DESCONHECIDO =
  'Resultado desconhecido. Reenvie a mesma transferência para confirmar ou consulte o histórico antes de iniciar outra.';

// Só orienta o usuário: o backend também recusa origem igual ao destino (422).
const diferenteDaOrigem: ValidatorFn = (controle): ValidationErrors | null => {
  const origem = controle.parent?.get('contaOrigemId')?.value;
  return origem !== undefined && origem !== '' && origem === controle.value
    ? { mesmaConta: true }
    : null;
};

@Component({
  selector: 'app-transferencias',
  host: { class: 'app-tela-financeira app-feedback' },
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatFormFieldModule,
    MatInputModule,
    MatButtonModule,
    MatIconModule,
    LogoBanco,
    MoedaPipe,
  ],
  templateUrl: './transferencias.html',
  styleUrl: './transferencias.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Transferencias {
  private readonly contasApi = inject(ContasService);
  private readonly api = inject(TransferenciasService);
  private readonly sessao = inject(SessaoService);
  private readonly tokenDaTela = this.sessao.token();
  private readonly diretiva = viewChild(FormGroupDirective);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly formatarData = formatarData;

  protected readonly contas = signal<Conta[]>([]);
  protected readonly estadoContas = signal<'carregando' | 'erro' | 'pronto'>('carregando');
  protected readonly erroContas = signal<string | null>(null);

  // Os nomes dos controles são os do backend: o campos[] do 400 cai no lugar certo.
  protected readonly form = inject(NonNullableFormBuilder).group({
    contaOrigemId: ['', [Validators.required]],
    contaDestinoId: ['', [Validators.required, diferenteDaOrigem]],
    descricao: ['', [Validators.required, Validators.maxLength(255)]],
    valor: ['', [Validators.required, validarValor]],
    data: [hojeNegocio(), [Validators.required]],
  });

  protected readonly enviando = signal(false);
  protected readonly pendente = signal(this.sessao.transferenciaPendente());
  protected readonly erro = signal<string | null>(null);
  // O que a API devolveu na última transferência. A mensagem de sucesso usa isto, e não o que foi digitado.
  protected readonly ultima = signal<Transferencia | null>(null);
  protected readonly historico = signal<Pagina<TransferenciaHistorico> | null>(null);
  protected readonly filtroHistorico = signal<number | null>(null);
  protected readonly estadoHistorico = signal<'carregando' | 'erro' | 'pronto'>('carregando');
  protected readonly erroHistorico = signal<string | null>(null);
  private consultaHistorico = 0;
  private paginaHistorico = 0;

  constructor() {
    const pedido = this.pendente();
    if (pedido) {
      const dados = pedido.dados;
      this.form.setValue({
        ...dados,
        contaOrigemId: String(dados.contaOrigemId),
        contaDestinoId: String(dados.contaDestinoId),
        valor: String(dados.valor).replace('.', ','),
      });
      this.form.disable({ emitEvent: false });
      this.erro.set(RESULTADO_DESCONHECIDO);
    }
    this.carregarContas();
    this.carregarHistorico();
    // Trocar a origem pode tornar o destino inválido (ou válido): reavalia.
    this.form.controls.contaOrigemId.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.form.controls.contaDestinoId.updateValueAndValidity());
  }

  protected filtrarHistorico(evento: Event): void {
    const valor = (evento.target as HTMLSelectElement).value;
    this.filtroHistorico.set(valor === '' ? null : Number(valor));
    this.carregarHistorico(0);
  }

  protected carregarHistorico(pagina = this.paginaHistorico): void {
    const consulta = ++this.consultaHistorico;
    this.paginaHistorico = pagina;
    this.estadoHistorico.set('carregando');
    this.api
      .listar(this.filtroHistorico(), pagina)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (historico) => {
          if (consulta !== this.consultaHistorico) return;
          this.historico.set(historico);
          this.estadoHistorico.set('pronto');
        },
        error: (erro: unknown) => {
          if (consulta !== this.consultaHistorico) return;
          this.erroHistorico.set(mensagemDeErro(erro));
          this.estadoHistorico.set('erro');
        },
      });
  }

  protected carregarContas(mostrarCarregando = true): void {
    if (mostrarCarregando) {
      this.estadoContas.set('carregando');
    }
    this.contasApi.listar().subscribe({
      next: (contas) => {
        this.contas.set(contas);
        this.estadoContas.set('pronto');
      },
      error: (erro: unknown) => {
        this.erroContas.set(mensagemDeErro(erro));
        this.estadoContas.set('erro');
      },
    });
  }

  protected transferir(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.enviando() || !this.mesmaSessao()) {
      return;
    }
    const v = this.form.getRawValue();
    const valor = converterValor(v.valor);
    if (valor === null) {
      return; // o validador já bloqueou; isto só satisfaz o tipo
    }

    this.erro.set(null);
    this.ultima.set(null);

    const pedido = this.pendente() ?? {
      chave: crypto.randomUUID(),
      dados: {
        contaOrigemId: Number(v.contaOrigemId),
        contaDestinoId: Number(v.contaDestinoId),
        descricao: v.descricao,
        valor,
        data: v.data,
      },
    };
    if (!this.sessao.guardarTransferencia(pedido)) {
      this.erro.set(
        'Não foi possível guardar o pedido nesta sessão. Verifique o armazenamento do navegador e tente novamente.',
      );
      return;
    }
    this.enviando.set(true);
    this.form.disable({ emitEvent: false });
    this.api
      .transferir(pedido.dados, pedido.chave)
      .pipe(takeUntilDestroyed(this.destroyRef), finalize(() => this.enviando.set(false)))
      .subscribe({
        next: (resposta) => {
          if (!this.mesmaSessao()) return;
          this.liberarFormulario();
          this.ultima.set(resposta);
          this.diretiva()?.resetForm({
            contaOrigemId: '',
            contaDestinoId: '',
            descricao: '',
            valor: '',
            data: hojeNegocio(),
          });
          // Os saldos novos vêm da API. O front não soma nem subtrai nada.
          this.carregarContas(false);
          this.carregarHistorico(0);
        },
        error: (erro: unknown) => {
          if (!this.mesmaSessao()) return;
          if (
            !(erro instanceof HttpErrorResponse) ||
            erro.status < 400 ||
            erro.status === 408 ||
            (erro.status === 429 && this.pendente()) ||
            erro.status >= 500
          ) {
            this.pendente.set(pedido);
            this.erro.set(RESULTADO_DESCONHECIDO);
            return;
          }
          this.liberarFormulario();
          this.erro.set(tratarErroDeEnvio(this.form, erro, null));
        },
      });
  }

  protected mesmaSessao(): boolean {
    return this.tokenDaTela !== null && this.sessao.token() === this.tokenDaTela;
  }

  protected liberarFormulario(): void {
    if (!this.mesmaSessao()) return;
    this.sessao.guardarTransferencia(null);
    this.pendente.set(null);
    this.erro.set(null);
    this.form.enable({ emitEvent: false });
  }

  protected nomeDaConta(id: number): string {
    return this.contas().find((c) => c.id === id)?.nome ?? `conta ${id}`;
  }
}
