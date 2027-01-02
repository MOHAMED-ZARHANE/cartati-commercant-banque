import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { Session } from '../services/session';
import { ConnexionPage } from './connexion';

const CONNECTE = {
  role: 'COMMERCANT',
  passwordChangeRequired: false,
  accessToken: 'jeton-1',
  expiresIn: 1800,
};

describe('Connexion', () => {
  let page: ComponentFixture<ConnexionPage>;
  let http: HttpTestingController;
  let session: Session;
  let naviguer: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    session = TestBed.inject(Session);
    naviguer = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    page = TestBed.createComponent(ConnexionPage);
    page.detectChanges();
  });

  afterEach(() => http.verify());

  function ecrire(champ: string, valeur: string): void {
    const element: HTMLInputElement = page.nativeElement.querySelector(`#${champ}`);
    element.value = valeur;
    element.dispatchEvent(new Event('input'));
    page.detectChanges();
  }

  function envoyer(): void {
    page.nativeElement.querySelector('form').dispatchEvent(new Event('submit'));
    page.detectChanges();
  }

  function seConnecter(): void {
    ecrire('telephone', '0633333333');
    ecrire('mot-de-passe', 'Secret12345');
    envoyer();
  }

  it('ouvre les ventes avec le jeton reçu, sans garder le mot de passe', () => {
    seConnecter();
    const demande = http.expectOne('/api/auth/login');
    expect(demande.request.body).toEqual({ phoneNumber: '0633333333', password: 'Secret12345' });
    demande.flush(CONNECTE);

    expect(session.jeton()).toBe('jeton-1');
    expect(JSON.stringify(sessionStorage)).not.toContain('Secret12345');
    expect(naviguer).toHaveBeenCalledWith('/ventes');
  });

  it('refuse un compte qui n’est pas commerçant', () => {
    seConnecter();
    http.expectOne('/api/auth/login').flush({ ...CONNECTE, role: 'CLIENT' });
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('n’est pas un compte commerçant');
    expect(session.jeton()).toBeNull();
    expect(naviguer).not.toHaveBeenCalled();
  });

  it('explique une erreur et permet de réessayer', () => {
    for (const [code, status, phrase] of [
      ['INVALID_CREDENTIALS', 401, 'Numéro ou mot de passe incorrect'],
      ['ACCOUNT_BLOCKED', 403, 'Ce compte est bloqué'],
      ['INTERNAL_ERROR', 500, 'Le service ne répond pas'],
    ] as const) {
      seConnecter();
      http.expectOne('/api/auth/login').flush({ code }, { status, statusText: 'Erreur' });
      page.detectChanges();
      expect(page.nativeElement.textContent).toContain(phrase);
    }
  });

  it('n’envoie rien si le numéro est mal écrit, ni deux fois avec un double clic', () => {
    ecrire('telephone', '123');
    ecrire('mot-de-passe', 'Secret12345');
    envoyer();
    http.expectNone('/api/auth/login');

    seConnecter();
    envoyer();
    http.expectOne('/api/auth/login').flush(CONNECTE);
  });

  it('fait changer le mot de passe provisoire, puis se reconnecte', () => {
    seConnecter();
    http
      .expectOne('/api/auth/login')
      .flush({ ...CONNECTE, passwordChangeRequired: true, accessToken: 'jeton-limite' });
    page.detectChanges();
    // Le jeton limité n'ouvre pas l'espace commerçant
    expect(session.jeton()).toBeNull();
    expect(page.nativeElement.textContent).toContain('Choisissez votre mot de passe');

    ecrire('nouveau', 'trop-simple');
    envoyer();
    http.expectNone('/api/auth/change-password');

    ecrire('nouveau', 'Nouveau12345');
    envoyer();
    const changement = http.expectOne('/api/auth/change-password');
    expect(changement.request.headers.get('Authorization')).toBe('Bearer jeton-limite');
    expect(changement.request.body).toEqual({
      currentPassword: 'Secret12345',
      newPassword: 'Nouveau12345',
    });
    changement.flush(null);
    const reconnexion = http.expectOne('/api/auth/login');
    expect(reconnexion.request.body.password).toBe('Nouveau12345');
    reconnexion.flush(CONNECTE);

    expect(session.jeton()).toBe('jeton-1');
    expect(naviguer).toHaveBeenCalledWith('/ventes');
  });
});
