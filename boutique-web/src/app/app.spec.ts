import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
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

  async function ouvrir(adresse: string): Promise<string> {
    const page = await RouterTestingHarness.create(adresse);
    return page.routeNativeElement?.textContent ?? '';
  }

  it('affiche le nom de la boutique', () => {
    const app = TestBed.createComponent(App);
    app.detectChanges();
    expect(app.nativeElement.querySelector('header').textContent).toContain('Boutique Maroua');
  });

  it('ouvre le catalogue sur /', async () => {
    expect(await ouvrir('/')).toContain('Nos produits');
  });

  it('ouvre la page de résultat avec le numéro du paiement', async () => {
    expect(await ouvrir('/paiement/xyz-789')).toContain('Paiement : xyz-789');
  });

  it('revient au catalogue si la page est inconnue', async () => {
    expect(await ouvrir('/page-inconnue')).toContain('Nos produits');
  });
});
