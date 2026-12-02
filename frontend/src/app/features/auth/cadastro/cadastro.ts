import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, ValidatorFn, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { tratarErroDeEnvio } from '../../../shared/forms/erros-do-servidor';

const limiteBCrypt: ValidatorFn = (controle) =>
  new TextEncoder().encode(controle.value).byteLength > 72 ? { limiteBytes: true } : null;

@Component({
  selector: 'app-cadastro',
  host: { class: 'app-auth app-feedback' },
  imports: [ReactiveFormsModule, RouterLink, MatFormFieldModule, MatInputModule, MatButtonModule],
  templateUrl: './cadastro.html',
  styleUrl: './cadastro.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Cadastro {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  // Espelha o contrato do backend só para orientar. A decisão final é da API.
  protected readonly form = inject(NonNullableFormBuilder).group({
    nome: ['', [Validators.required, Validators.maxLength(255)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(255)]],
    senha: ['', [Validators.required, Validators.minLength(8), limiteBCrypt]],
  });

  protected readonly enviando = signal(false);
  protected readonly senhaVisivel = signal(false);
  protected readonly erro = signal<string | null>(null);

  protected cadastrar(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.enviando()) {
      return;
    }

    this.enviando.set(true);
    this.erro.set(null);

    this.auth
      .cadastrar(this.form.getRawValue())
      .pipe(finalize(() => this.enviando.set(false)))
      .subscribe({
        next: () => {
          void this.router.navigate(['/login'], { queryParams: { cadastro: 'ok' } });
        },
        error: (erro: unknown) => this.erro.set(tratarErroDeEnvio(this.form, erro, 'email')),
      });
  }
}
