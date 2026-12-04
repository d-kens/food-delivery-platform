import { Location } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { NgIcon, provideIcons } from '@ng-icons/core';
import { heroCheckCircle, heroEnvelope, heroLink } from '@ng-icons/heroicons/outline';
import { finalize } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { genericErrorMessage, statusOf } from '../../../core/http/problem-detail';
import { FormAlert } from '../../../shared/forms/form-alert';
import { Spinner } from '../../../shared/spinner/spinner';

@Component({
  selector: 'app-verify-email',
  imports: [RouterLink, NgIcon, FormAlert, Spinner],
  viewProviders: [provideIcons({ heroCheckCircle, heroEnvelope, heroLink })],
  templateUrl: './verify-email.html',
})
export class VerifyEmail {
  private readonly token = inject(ActivatedRoute).snapshot.queryParamMap.get('token');

  protected readonly auth = inject(AuthService);
  protected readonly linkInvalid = signal(!this.token);
  protected readonly verified = signal(false);
  protected readonly submitting = signal(false);
  protected readonly formError = signal<string | null>(null);

  constructor() {
    if (this.token) {
      inject(Location).replaceState('/verify-email');
    }
  }

  protected confirm(): void {
    if (this.submitting() || !this.token) {
      return;
    }
    this.formError.set(null);
    this.submitting.set(true);
    this.auth
      .verifyEmail(this.token)
      .pipe(finalize(() => this.submitting.set(false)))
      .subscribe({
        next: () => this.verified.set(true),
        error: (error) => {
          if (statusOf(error) === 400) {
            this.linkInvalid.set(true);
            return;
          }
          this.formError.set(genericErrorMessage(error));
        },
      });
  }
}
