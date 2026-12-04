import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { ToastService } from '../../shared/toast/toast.service';
import { userResponse } from '../../testing/users';
import { VerifyEmailBanner } from './verify-email-banner';

describe('VerifyEmailBanner', () => {
  let http: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [VerifyEmailBanner],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => http.verify());

  const render = async () => {
    const fixture = TestBed.createComponent(VerifyEmailBanner);
    await fixture.whenStable();
    return fixture;
  };

  it('should be hidden when logged out', async () => {
    const fixture = await render();

    expect(fixture.nativeElement.textContent.trim()).toBe('');
  });

  it('should be hidden when the email is verified', async () => {
    auth.updateSessionUser(userResponse({ emailVerified: true }));
    const fixture = await render();

    expect(fixture.nativeElement.textContent.trim()).toBe('');
  });

  it('should show the email when it is not verified', async () => {
    auth.updateSessionUser(userResponse({ emailVerified: false }));
    const fixture = await render();

    expect(fixture.nativeElement.textContent).toContain('Verify your email');
    expect(fixture.nativeElement.textContent).toContain('jane.doe@gmail.com');
  });

  it('should resend the link and show a toast', async () => {
    auth.updateSessionUser(userResponse({ emailVerified: false }));
    const fixture = await render();

    fixture.nativeElement.querySelector('button').click();
    http
      .expectOne('/api/identity-service/users/me/email/verification')
      .flush(null, { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();

    expect(
      TestBed.inject(ToastService)
        .toasts()
        .map((t) => t.text),
    ).toEqual(['Verification link sent. Check your inbox.']);
  });

  it('should show an error when resending fails', async () => {
    auth.updateSessionUser(userResponse({ emailVerified: false }));
    const fixture = await render();

    fixture.nativeElement.querySelector('button').click();
    http
      .expectOne('/api/identity-service/users/me/email/verification')
      .flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();

    expect(fixture.nativeElement.querySelector('[role="alert"]')?.textContent).toContain(
      'Something went wrong',
    );
  });
});
