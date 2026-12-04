import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Footer } from '../footer/footer';
import { Header } from '../header/header';
import { VerifyEmailBanner } from '../verify-email-banner/verify-email-banner';

@Component({
  selector: 'app-main-layout',
  imports: [RouterOutlet, Header, VerifyEmailBanner, Footer],
  template: `
    <app-header />
    <app-verify-email-banner />
    <main>
      <router-outlet />
    </main>
    <app-footer />
  `,
})
export class MainLayout {}
