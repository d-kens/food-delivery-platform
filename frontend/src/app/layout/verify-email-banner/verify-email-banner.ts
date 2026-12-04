import { Component, computed, inject, signal } from '@angular/core';
import { finalize } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { genericErrorMessage } from '../../core/http/problem-detail';
import { UsersService } from '../../core/users/users.service';
import { ToastService } from '../../shared/toast/toast.service';

@Component({
  selector: 'app-verify-email-banner',
  template: `
    @if (show()) {
      <div class="border-b border-amber-200 bg-amber-50 text-sm text-amber-900">
        <div
          class="mx-auto flex max-w-7xl flex-wrap items-center gap-x-4 gap-y-1 px-4 py-2.5 sm:px-6 lg:px-8"
        >
          <p>
            Verify your email. We sent a link to <strong>{{ auth.user()?.email }}</strong
            >.
          </p>
          <button
            type="button"
            class="font-semibold underline underline-offset-2 disabled:opacity-60"
            [disabled]="sending()"
            (click)="resend()"
          >
            {{ sending() ? 'Sending…' : 'Resend link' }}
          </button>
          @if (error()) {
            <p class="text-red-700" role="alert">{{ error() }}</p>
          }
        </div>
      </div>
    }
  `,
})
export class VerifyEmailBanner {
  private readonly users = inject(UsersService);
  private readonly toast = inject(ToastService);

  protected readonly auth = inject(AuthService);
  protected readonly show = computed(() => {
    const user = this.auth.user();
    return user !== null && !user.emailVerified;
  });
  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);

  protected resend(): void {
    if (this.sending()) {
      return;
    }
    this.error.set(null);
    this.sending.set(true);
    this.users
      .requestEmailVerification()
      .pipe(finalize(() => this.sending.set(false)))
      .subscribe({
        next: () => this.toast.success('Verification link sent. Check your inbox.'),
        error: (error) => this.error.set(genericErrorMessage(error)),
      });
  }
}
