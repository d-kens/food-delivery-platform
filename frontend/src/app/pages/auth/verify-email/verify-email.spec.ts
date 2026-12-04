import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { AuthService } from '../../../core/auth/auth.service';
import { userResponse } from '../../../testing/users';
import { VerifyEmail } from './verify-email';

describe('VerifyEmail', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: 'verify-email', component: VerifyEmail }]),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
  });

  afterEach(() => http.verify());

  const page = () => harness.routeNativeElement!;

  const open = async (url: string) => {
    await harness.navigateByUrl(url);
    await harness.fixture.whenStable();
  };

  const clickVerify = async () => {
    [...page().querySelectorAll('button')]
      .find((b) => b.textContent?.includes('Verify email'))!
      .click();
    await harness.fixture.whenStable();
  };

  const respond = async (body: object | null, status: number, statusText: string) => {
    http.expectOne('/api/identity-service/auth/verify-email').flush(body, { status, statusText });
    await harness.fixture.whenStable();
  };

  it('should wait for the user to confirm and remove the token from the address bar', async () => {
    await open('/verify-email?token=raw-token');

    expect(TestBed.inject(Location).path()).toBe('/verify-email');
    expect(page().querySelector('h1')?.textContent).toContain('Verify your email');
    http.expectNone('/api/identity-service/auth/verify-email');
  });

  it('should send the token when the user confirms', async () => {
    await open('/verify-email?token=raw-token');
    await clickVerify();

    expect(http.expectOne('/api/identity-service/auth/verify-email').request.body).toEqual({
      token: 'raw-token',
    });
  });

  it('should show success with a log in link when logged out', async () => {
    await open('/verify-email?token=raw-token');
    await clickVerify();
    await respond(null, 204, 'No Content');

    expect(page().querySelector('h1')?.textContent).toContain('Your email is verified');
    expect(page().querySelector('a[href="/login"]')).not.toBeNull();
  });

  it('should refresh the session and link home when logged in', async () => {
    const auth = TestBed.inject(AuthService);
    auth.updateSessionUser(userResponse({ emailVerified: false }));
    await open('/verify-email?token=raw-token');
    await clickVerify();
    await respond(null, 204, 'No Content');
    http
      .expectOne('/api/identity-service/auth/refresh-token')
      .flush(userResponse({ emailVerified: true }));
    await harness.fixture.whenStable();

    expect(auth.user()?.emailVerified).toBe(true);
    expect(page().querySelector('a[href="/"]')?.textContent).toContain('Start ordering');
  });

  it('should show the invalid link state when the server rejects the token', async () => {
    await open('/verify-email?token=expired-token');
    await clickVerify();
    await respond({ detail: 'This link is invalid or has expired' }, 400, 'Bad Request');

    expect(page().querySelector('h1')?.textContent).toContain('invalid or has expired');
  });

  it('should show an error banner when the server fails', async () => {
    await open('/verify-email?token=raw-token');
    await clickVerify();
    await respond(null, 500, 'Server Error');

    expect(page().querySelector('[role="alert"]')?.textContent).toContain('Something went wrong');
  });

  it('should show the invalid link state when there is no token', async () => {
    await open('/verify-email');

    expect(page().querySelector('h1')?.textContent).toContain('invalid or has expired');
  });
});
