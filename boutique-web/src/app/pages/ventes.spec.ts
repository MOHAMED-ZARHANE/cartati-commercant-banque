import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Vente } from '../services/commercant-api';
import { VentesPage } from './ventes';

const VENTE: Vente = {
  transactionId: 't1',
  createdAt: '2027-01-02T10:15:30Z',
  status: 'AUTORISEE',
  amount: 19990,
  refundedTotal: 0,
  maskedPan: '999901******0011',
};

describe('Ventes', () => {
  let page: ComponentFixture<VentesPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    page = TestBed.createComponent(VentesPage);
    page.detectChanges();
  });

  afterEach(() => {
    page.destroy();
    vi.advanceTimersByTime(10_000);
    http.verify();
    vi.useRealTimers();
  });

  function liste(): TestRequest {
    return http.expectOne((d) => d.url === '/api/merchants/me/payments');
  }

  function recevoir(content: Vente[], totalElements = content.length): void {
    liste().flush({ content, totalElements });
    page.detectChanges();
  }

  function texte(): string {
    return page.nativeElement.textContent;
  }

  function bouton(nom: string): HTMLButtonElement | undefined {
    const boutons: HTMLButtonElement[] = Array.from(page.nativeElement.querySelectorAll('button'));
    return boutons.find((b) => b.textContent!.includes(nom));
  }

  function cliquer(nom: string): void {
    bouton(nom)!.click();
    page.detectChanges();
  }

  it('montre le montant, l’état et la raison d’un refus', () => {
    recevoir([
      VENTE,
      { ...VENTE, transactionId: 't2', status: 'REFUSEE', refusalCode: 'SOLDE_INSUFFISANT' },
    ]);

    expect(texte()).toContain('199,90 DH');
    expect(texte()).toContain('À encaisser');
    expect(texte()).toContain('999901******0011');
    expect(texte()).toContain('Refusée');
    expect(texte()).toContain('Solde insuffisant');
  });

  it('encaisse une fois, même avec un double clic', () => {
    recevoir([VENTE]);

    const encaisser = bouton('Encaisser')!;
    encaisser.click();
    encaisser.click();
    http
      .expectOne({ method: 'POST', url: '/api/merchants/me/payments/t1/capture' })
      .flush({ ...VENTE, status: 'CAPTUREE' });
    recevoir([{ ...VENTE, status: 'CAPTUREE' }]);

    expect(texte()).toContain('Encaissée');
    expect(bouton('Encaisser')).toBeUndefined();
    expect(bouton('Annuler la vente')).toBeUndefined();
  });

  it('demande une confirmation avant d’annuler', () => {
    recevoir([VENTE]);

    cliquer('Annuler la vente');
    http.expectNone('/api/merchants/me/payments/t1/cancel');
    cliquer('Fermer');
    cliquer('Annuler la vente');
    cliquer('Confirmer');
    http
      .expectOne({ method: 'POST', url: '/api/merchants/me/payments/t1/cancel' })
      .flush({ ...VENTE, status: 'ANNULEE' });
    recevoir([{ ...VENTE, status: 'ANNULEE' }]);

    expect(texte()).toContain('Annulée');
  });

  it('suit une demande que le switch n’a pas encore confirmée', () => {
    recevoir([{ ...VENTE, pendingAction: 'ENCAISSEMENT' }]);
    expect(texte()).toContain('Encaissement en cours');
    expect(bouton('Encaisser')).toBeUndefined();

    vi.advanceTimersByTime(5000);
    recevoir([{ ...VENTE, status: 'CAPTUREE' }]);
    expect(texte()).toContain('Encaissée');

    // Plus rien à attendre : la page arrête de demander
    vi.advanceTimersByTime(60_000);
  });

  it('oublie une liste demandée avant le clic', () => {
    recevoir([VENTE, { ...VENTE, transactionId: 't2', status: 'EN_ATTENTE' }]);
    vi.advanceTimersByTime(5000);
    const ancienne = liste();

    cliquer('Encaisser');
    expect(ancienne.cancelled).toBe(true);

    http.expectOne('/api/merchants/me/payments/t1/capture').flush({ ...VENTE, status: 'CAPTUREE' });
    recevoir([{ ...VENTE, status: 'CAPTUREE' }]);
  });

  it('relit la liste quand une action échoue', () => {
    recevoir([VENTE]);
    cliquer('Encaisser');
    http
      .expectOne('/api/merchants/me/payments/t1/capture')
      .flush({ code: 'INVALID_TRANSITION' }, { status: 409, statusText: 'Conflict' });
    recevoir([{ ...VENTE, status: 'ANNULEE' }]);

    expect(texte()).toContain('Cette vente a changé entre-temps');
    expect(texte()).toContain('Annulée');
  });

  it('change de page', () => {
    recevoir([VENTE], 45);
    expect(texte()).toContain('Page 1 sur 3');

    cliquer('Plus anciennes');
    const deuxieme = liste();
    expect(deuxieme.request.params.get('page')).toBe('1');
    deuxieme.flush({ content: [VENTE], totalElements: 45 });
    page.detectChanges();
    expect(texte()).toContain('Page 2 sur 3');
  });

  it('explique pourquoi la liste est vide, et réessaie après une panne', () => {
    liste().error(new ProgressEvent('error'));
    page.detectChanges();
    expect(texte()).toContain('Le service ne répond pas');

    vi.advanceTimersByTime(5000);
    liste().flush({ code: 'FORBIDDEN_OPERATION' }, { status: 403, statusText: 'Forbidden' });
    page.detectChanges();
    expect(texte()).toContain('Aucun commerce n’est lié à ce compte');
    vi.advanceTimersByTime(60_000);
  });
});
