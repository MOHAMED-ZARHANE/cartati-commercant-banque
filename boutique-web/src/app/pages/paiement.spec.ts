import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { PaiementPage } from './paiement';

const COMMANDE = {
  id: 'c1',
  total: 39980,
  lines: [{ productName: 'Coussin', unitPrice: 19990, quantity: 2 }],
};

describe('Paiement', () => {
  let page: ComponentFixture<PaiementPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    page = TestBed.createComponent(PaiementPage);
    page.componentRef.setInput('orderId', 'c1');
    http = TestBed.inject(HttpTestingController);
    page.detectChanges();
  });

  afterEach(() => http.verify());

  function champ(id: string): HTMLInputElement {
    return page.nativeElement.querySelector(`#${id}`);
  }

  function remplir(numero: string, expiration: string, cvv: string): void {
    http.expectOne('/api/shop/orders/c1').flush(COMMANDE);
    page.detectChanges();
    for (const [id, valeur] of Object.entries({ numero, expiration, cvv })) {
      champ(id).value = valeur;
      champ(id).dispatchEvent(new Event('input'));
      champ(id).dispatchEvent(new Event('blur'));
    }
    page.detectChanges();
  }

  function boutonPayer(): HTMLButtonElement {
    return page.nativeElement.querySelector('button[type=submit]');
  }

  function envoyer(): void {
    page.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    page.detectChanges();
  }

  it('envoie la carte une seule fois, vide les champs et ouvre le résultat', () => {
    const naviguer = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    remplir('9999 0100 0000 0011', '05/29', '739');
    expect(boutonPayer().textContent).toContain('399,80 DH');
    expect(boutonPayer().disabled).toBe(false);

    envoyer();
    envoyer();

    const demande = http.expectOne('/api/shop/orders/c1/payments');
    expect(demande.request.body).toEqual({
      pan: '9999010000000011',
      expiry: '2029-05',
      cvv: '739',
    });
    expect(champ('numero').value).toBe('');
    expect(champ('cvv').value).toBe('');
    expect(boutonPayer().disabled).toBe(true);

    demande.flush({ transactionId: 't1', status: 'EN_ATTENTE' });
    expect(naviguer).toHaveBeenCalledWith(['/paiement', 't1'], { replaceUrl: true });
  });

  it('ouvre la page OTP de la banque puis confirme une seule fois', () => {
    const naviguer = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    remplir('9999 0100 0000 0011', '05/29', '739');
    envoyer();
    http.expectOne('/api/shop/orders/c1/payments').flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'EN_ATTENTE',
      amount: 39980,
      otpUrl: 'http://localhost:4300/otp/auth-1',
    });
    page.detectChanges();

    const lienOtp: HTMLAnchorElement = page.nativeElement.querySelector('a.bouton');
    expect(lienOtp.href).toBe('http://localhost:4300/otp/auth-1');
    expect(lienOtp.target).toBe('_blank');
    expect(page.nativeElement.textContent).toContain('Votre banque vous a envoyé un code');

    const confirmer: HTMLButtonElement = page.nativeElement.querySelector('button[type=button]');
    expect(confirmer.textContent).toContain('J’ai validé mon code');
    confirmer.click();
    page.detectChanges();
    expect(confirmer.disabled).toBe(true);
    confirmer.click();

    http.expectOne({ method: 'POST', url: '/api/shop/payments/t-otp/confirm' }).flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'AUTORISEE',
      amount: 39980,
      authorizationCode: 'A1B2C3',
    });
    expect(naviguer).toHaveBeenCalledWith(['/paiement', 't-otp'], { replaceUrl: true });
  });

  it('ouvre le résultat après un code OTP refusé par la banque', () => {
    const naviguer = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    remplir('9999 0100 0000 0011', '05/29', '739');
    envoyer();
    http.expectOne('/api/shop/orders/c1/payments').flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'EN_ATTENTE',
      amount: 39980,
      otpUrl: 'http://localhost:4300/otp/auth-1',
    });
    page.detectChanges();
    page.nativeElement.querySelector('button[type=button]').click();

    http.expectOne({ method: 'POST', url: '/api/shop/payments/t-otp/confirm' }).flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'REFUSEE',
      refusalCode: 'OTP_INVALIDE',
      amount: 39980,
    });

    expect(naviguer).toHaveBeenCalledWith(['/paiement', 't-otp'], { replaceUrl: true });
  });

  it('permet de réessayer après une coupure réseau sans afficher l’erreur deux fois', () => {
    const naviguer = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    remplir('9999 0100 0000 0011', '05/29', '739');
    envoyer();
    http.expectOne('/api/shop/orders/c1/payments').flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'EN_ATTENTE',
      amount: 39980,
      otpUrl: 'http://localhost:4300/otp/auth-1',
    });
    page.detectChanges();

    const confirmer: HTMLButtonElement = page.nativeElement.querySelector('button[type=button]');
    confirmer.click();
    page.detectChanges();
    http.expectOne({ method: 'POST', url: '/api/shop/payments/t-otp/confirm' }).error(new ProgressEvent('error'));
    page.detectChanges();

    expect(confirmer.disabled).toBe(false);
    expect(confirmer.textContent).toContain('J’ai validé mon code');
    expect(page.nativeElement.querySelectorAll('[role=alert]').length).toBe(1);
    expect(page.nativeElement.textContent).toContain('Réessayez');
    expect(page.nativeElement.textContent).toContain('Vérifier le statut du paiement');

    confirmer.click();
    page.detectChanges();
    expect(confirmer.disabled).toBe(true);
    http.expectOne({ method: 'POST', url: '/api/shop/payments/t-otp/confirm' }).flush({
      transactionId: 't-otp',
      orderId: 'c1',
      status: 'AUTORISEE',
      amount: 39980,
      authorizationCode: 'A1B2C3',
    });
    expect(naviguer).toHaveBeenCalledWith(['/paiement', 't-otp'], { replaceUrl: true });
  });

  it('ajoute les espaces du numéro et la barre de la date', () => {
    remplir('9999010000000011', '0529', '739');

    expect(champ('numero').value).toBe('9999 0100 0000 0011');
    expect(champ('expiration').value).toBe('05/29');
    expect(boutonPayer().disabled).toBe(false);
  });

  it('bloque une carte mal écrite et explique pourquoi', () => {
    remplir('9999 0100', '13/29', '12');

    expect(boutonPayer().disabled).toBe(true);
    const texte = page.nativeElement.textContent;
    expect(texte).toContain('16 chiffres');
    expect(texte).toContain('Écrire comme 05/29');
    expect(texte).toContain('3 chiffres');

    envoyer();
    http.expectNone('/api/shop/orders/c1/payments');
  });

  it('permet de réessayer si le service ne répond pas', () => {
    remplir('9999010000000011', '05/29', '739');
    envoyer();
    http.expectOne('/api/shop/orders/c1/payments').error(new ProgressEvent('error'));
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('ne sera pas payée deux fois');
    expect(boutonPayer().textContent).toContain('Payer');
  });

  it("dit quand la commande n'existe pas", () => {
    http
      .expectOne('/api/shop/orders/c1')
      .flush({ code: 'UNKNOWN_RESOURCE' }, { status: 404, statusText: 'Not Found' });
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain("Cette commande n'existe pas");
  });
});
