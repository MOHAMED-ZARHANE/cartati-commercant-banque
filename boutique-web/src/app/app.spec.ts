import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { App } from './app';
import { routes } from './app.routes';
import { jetonInterceptor } from './services/jeton.interceptor';
import { Session } from './services/session';

describe('Boutique', () => {
  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([jetonInterceptor])),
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

  it('demande une connexion avant de montrer les ventes', async () => {
    const page = await RouterTestingHarness.create('/ventes');

    expect(TestBed.inject(Router).url).toBe('/connexion');
    expect(page.routeNativeElement?.textContent).toContain('Espace commerçant');
  });

  it('envoie le jeton pour les ventes, mais jamais pour la boutique', async () => {
    const http = TestBed.inject(HttpTestingController);
    TestBed.inject(Session).ouvrir('jeton-1', 1800);

    const page = await RouterTestingHarness.create('/ventes');
    const ventes = http.expectOne((d) => d.url === '/api/merchants/me/payments');
    expect(ventes.request.headers.get('Authorization')).toBe('Bearer jeton-1');
    ventes.flush({ content: [], totalElements: 0 });

    await page.navigateByUrl('/');
    const produits = http.expectOne('/api/shop/products');
    expect(produits.request.headers.has('Authorization')).toBe(false);
    produits.flush([]);
  });

  it('revient à la connexion quand le jeton a expiré', async () => {
    const session = TestBed.inject(Session);
    session.ouvrir('jeton-1', 1800);
    await RouterTestingHarness.create('/ventes');

    TestBed.inject(HttpTestingController)
      .expectOne((d) => d.url === '/api/merchants/me/payments')
      .flush({ code: 'UNAUTHENTICATED' }, { status: 401, statusText: 'Unauthorized' });

    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe('/connexion'));
    expect(session.ouverte()).toBe(false);
    expect(sessionStorage.length).toBe(0);
  });

  it('oublie le jeton à la déconnexion', () => {
    TestBed.inject(Session).ouvrir('jeton-1', 1800);
    const app = TestBed.createComponent(App);
    app.detectChanges();
    expect(app.nativeElement.querySelector('nav').textContent).toContain('Mes ventes');

    app.nativeElement.querySelector('nav button').click();
    app.detectChanges();

    expect(app.nativeElement.querySelector('nav').textContent).toContain('Espace commerçant');
    expect(sessionStorage.length).toBe(0);
  });

  it('revient au catalogue si la page est inconnue', async () => {
    expect(await ouvrir('/page-inconnue')).toContain('Artisanat marocain');
  });
});
