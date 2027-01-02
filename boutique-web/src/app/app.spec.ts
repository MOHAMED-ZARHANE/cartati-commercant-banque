import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { App } from './app';
import { routes } from './app.routes';

describe('Boutique', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter(routes, withComponentInputBinding()),
      ],
    });
  });

  afterEach(() => TestBed.inject(HttpTestingController).verify());

  async function ouvrir(adresse: string): Promise<string> {
    const page = await RouterTestingHarness.create(adresse);
    if (adresse === '/' || adresse === '/page-inconnue') {
      TestBed.inject(HttpTestingController).expectOne('/api/shop/products').flush([]);
      page.detectChanges();
    }
    return page.routeNativeElement?.textContent ?? '';
  }

  it('affiche le nom de la boutique', () => {
    const app = TestBed.createComponent(App);
    app.detectChanges();
    expect(app.nativeElement.querySelector('header').textContent).toContain('Boutique Maroua');
  });

  it('ouvre le catalogue sur /', async () => {
    expect(await ouvrir('/')).toContain('Artisanat marocain');
  });

  it('lit le paiement et affiche son résultat', async () => {
    const page = await RouterTestingHarness.create('/paiement/xyz-789');
    TestBed.inject(HttpTestingController)
      .expectOne('/api/shop/payments/xyz-789')
      .flush({
        transactionId: 'xyz-789',
        orderId: 'commande-1',
        status: 'AUTORISEE',
        amount: 19990,
        maskedPan: '999901******0011',
        authorizationCode: 'A1B2C3',
        updatedAt: '2026-12-29T10:16:10Z',
      });
    page.detectChanges();

    expect(page.routeNativeElement?.textContent).toContain('Paiement accepté');
    expect(page.routeNativeElement?.textContent).toContain('999901******0011');
    expect(page.routeNativeElement?.textContent).toContain('xyz-789');
  });

  it('confirme le paiement quand la banque ramène le client', async () => {
    await RouterTestingHarness.create('/paiement/xyz-789?retour=1');

    TestBed.inject(HttpTestingController)
      .expectOne({ method: 'POST', url: '/api/shop/payments/xyz-789/confirm' })
      .flush({ transactionId: 'xyz-789', orderId: 'commande-1', status: 'REFUSEE', amount: 19990 });
  });

  it('revient au catalogue si la page est inconnue', async () => {
    expect(await ouvrir('/page-inconnue')).toContain('Artisanat marocain');
  });
});
