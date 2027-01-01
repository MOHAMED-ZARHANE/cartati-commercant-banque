import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { ResultatPage } from './resultat';

const PAIEMENT = {
  transactionId: 't1',
  orderId: 'c1',
  amount: 19990,
  maskedPan: '999901******0011',
  updatedAt: '2026-12-29T10:16:10Z',
};

describe('Résultat du paiement', () => {
  let page: ComponentFixture<ResultatPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    page = TestBed.createComponent(ResultatPage);
    page.componentRef.setInput('transactionId', 't1');
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    http.verify();
  });

  function charger(status: string, details: Record<string, unknown> = {}): void {
    page.detectChanges();
    http.expectOne('/api/shop/payments/t1').flush({ ...PAIEMENT, status, ...details });
    page.detectChanges();
  }

  it('affiche la phrase correspondant au refus et le montant en DH', () => {
    charger('REFUSEE', { refusalCode: 'SOLDE_INSUFFISANT' });

    expect(page.nativeElement.textContent).toContain('Paiement refusé');
    expect(page.nativeElement.textContent).toContain('Le solde du compte est insuffisant.');
  });

  it('affiche le montant en DH après autorisation', () => {
    charger('AUTORISEE', { authorizationCode: 'A1B2C3' });

    expect(page.nativeElement.textContent).toContain('Paiement accepté');
    expect(page.nativeElement.textContent).toContain('199,90 DH');
  });

  it.each([
    ['999901******0011', 'Classique'],
    ['999902******0011', 'Prépayée'],
    ['999903******0011', 'Virtuelle'],
  ])('affiche le type de la carte masquée %s', (maskedPan, type) => {
    charger('AUTORISEE', { maskedPan });

    const details: string[] = Array.from<HTMLElement>(
      page.nativeElement.querySelectorAll('dt, dd'),
    ).map((e) => e.textContent ?? '');
    expect(details[details.indexOf('Type de carte') + 1]).toBe(type);
  });

  it('n’invente pas de type si le préfixe est inconnu', () => {
    charger('REFUSEE', { maskedPan: '888888******0011' });

    expect(page.nativeElement.textContent).not.toContain('Type de carte');
  });

  it('affiche clairement un paiement en attente', () => {
    charger('EN_ATTENTE');

    expect(page.nativeElement.textContent).toContain('Paiement en attente');
    expect(page.nativeElement.textContent).toContain('Ne payez pas une deuxième fois.');
  });

  it('affiche une annulation et permet de réessayer', () => {
    charger('ANNULEE');

    expect(page.nativeElement.textContent).toContain('Paiement annulé');
    expect(page.nativeElement.textContent).toContain('Vous n’êtes pas débité.');
    expect(page.nativeElement.querySelector('a.bouton')?.textContent).toContain('Réessayer');
  });

  it('continue le polling après une coupure réseau et s’arrête quand le statut change', async () => {
    vi.useFakeTimers();
    page.detectChanges();
    http.expectOne('/api/shop/payments/t1').flush({ ...PAIEMENT, status: 'EN_ATTENTE' });
    page.detectChanges();

    await vi.advanceTimersByTimeAsync(5000);
    http.expectOne('/api/shop/payments/t1').error(new ProgressEvent('error'));
    page.detectChanges();
    expect(page.nativeElement.textContent).toContain('Je continue à vérifier le paiement automatiquement.');
    expect(page.nativeElement.textContent).toContain('Paiement en attente');

    await vi.advanceTimersByTimeAsync(5000);
    http.expectOne('/api/shop/payments/t1').flush({
      ...PAIEMENT,
      status: 'AUTORISEE',
      authorizationCode: 'A1B2C3',
    });
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('Paiement accepté');
    await vi.advanceTimersByTimeAsync(15000);
    http.expectNone('/api/shop/payments/t1');
  });

  it('ne coupe pas une réponse qui dure plus de cinq secondes', async () => {
    vi.useFakeTimers();
    page.detectChanges();
    const requeteLente = http.expectOne('/api/shop/payments/t1');

    await vi.advanceTimersByTimeAsync(6000);
    http.expectNone('/api/shop/payments/t1');
    requeteLente.flush({ ...PAIEMENT, status: 'EN_ATTENTE' });
    page.detectChanges();

    await vi.advanceTimersByTimeAsync(4999);
    http.expectNone('/api/shop/payments/t1');
    await vi.advanceTimersByTimeAsync(1);
    http.expectOne('/api/shop/payments/t1').flush({ ...PAIEMENT, status: 'AUTORISEE' });
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('Paiement accepté');
  });

  it('signale un paiement introuvable au lieu d’une coupure réseau', async () => {
    vi.useFakeTimers();
    page.detectChanges();
    http
      .expectOne('/api/shop/payments/t1')
      .flush({ code: 'UNKNOWN_RESOURCE' }, { status: 404, statusText: 'Not Found' });
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('Paiement introuvable');
    expect(page.nativeElement.textContent).not.toContain('Connexion interrompue');
    await vi.advanceTimersByTimeAsync(15000);
    http.expectNone('/api/shop/payments/t1');
  });
});
