import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Remboursement, Vente } from '../services/commercant-api';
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

  function ecrire(champ: HTMLInputElement, valeur: string): void {
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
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

  it('rembourse une partie, puis propose le reste', () => {
    const encaissee: Vente = { ...VENTE, status: 'CAPTUREE' };
    recevoir([encaissee]);
    cliquer('Rembourser');
    const montant: HTMLInputElement = page.nativeElement.querySelector('input');
    expect(montant.value).toBe('199,90');

    ecrire(montant, '50,5');
    expect(texte()).toContain('Rembourser 50,50 DH');
    const envoyer = bouton('Rembourser 50,50 DH')!;
    envoyer.click();
    envoyer.click();
    const demande = http.expectOne('/api/merchants/me/payments/t1/refunds');
    expect(demande.request.body.amount).toBe(5050);
    expect(demande.request.body.refundId).toMatch(/^[0-9a-f-]{36}$/);

    const refunds: Remboursement[] = [
      { refundId: 'r1', amount: 5050, status: 'EFFECTUE', requestedAt: VENTE.createdAt },
    ];
    demande.flush(encaissee);
    recevoir([{ ...encaissee, refundedTotal: 5050, refunds }]);
    expect(texte()).toContain('Remboursée en partie');
    expect(texte()).toContain('Remboursement de 50,50 DH');

    cliquer('Rembourser');
    expect(page.nativeElement.querySelector('input').value).toBe('149,40');
  });

  it('refuse un montant mal écrit ou trop grand', () => {
    recevoir([{ ...VENTE, status: 'CAPTUREE' }]);
    cliquer('Rembourser');
    const montant: HTMLInputElement = page.nativeElement.querySelector('input');

    for (const faux of ['', '0', '-5', 'abc', '199,91', '10,999', '1e2']) {
      ecrire(montant, faux);
      expect(page.nativeElement.querySelector('button[type=submit]').disabled, faux).toBe(true);
    }
    ecrire(montant, '199.90');
    expect(page.nativeElement.querySelector('button[type=submit]').disabled).toBe(false);
  });

  it('compte un remboursement en attente, mais pas un remboursement refusé', () => {
    const refunds: Remboursement[] = [
      { refundId: 'r1', amount: 15000, status: 'EN_ATTENTE', requestedAt: VENTE.createdAt },
      { refundId: 'r2', amount: 4990, status: 'REFUSE', requestedAt: VENTE.createdAt },
    ];
    recevoir([{ ...VENTE, status: 'CAPTUREE', refunds }]);
    expect(texte()).toContain('en attente de la banque');
    expect(texte()).toContain('refusé par la banque');
    cliquer('Rembourser');
    expect(page.nativeElement.querySelector('input').value).toBe('49,90');
    cliquer('Fermer');

    // La page suit le remboursement en attente, puis s'arrête quand tout est rendu
    vi.advanceTimersByTime(5000);
    recevoir([{ ...VENTE, status: 'REMBOURSEE', refundedTotal: 19990 }]);
    expect(texte()).toContain('Remboursée');
    expect(bouton('Rembourser')).toBeUndefined();
    vi.advanceTimersByTime(60_000);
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
