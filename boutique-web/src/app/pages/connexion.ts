import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { switchMap } from 'rxjs';

import { CommercantApi, Connecte } from '../services/commercant-api';
import { Session } from '../services/session';

const MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: 'Numéro ou mot de passe incorrect.',
  ACCOUNT_BLOCKED: 'Ce compte est bloqué. Contactez l’administrateur.',
  INVALID_PASSWORD_CHANGE: 'Le nouveau mot de passe doit être différent de l’ancien.',
};

@Component({
  selector: 'app-connexion',
  imports: [ReactiveFormsModule],
  templateUrl: './connexion.html',
  styleUrl: './connexion.css',
})
export class ConnexionPage {
  private readonly api = inject(CommercantApi);
  private readonly session = inject(Session);
  private readonly router = inject(Router);
  private readonly formulaires = inject(NonNullableFormBuilder);

  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  /** Jeton limité, reçu avec un mot de passe provisoire. Il ne permet que de changer ce mot de passe. */
  protected readonly jetonProvisoire = signal('');

  protected readonly connexion = this.formulaires.group({
    telephone: ['', [Validators.required, Validators.pattern(/^0[5-7]\d{8}$/)]],
    motDePasse: ['', Validators.required],
  });

  // Les mêmes règles que user-service
  protected readonly changement = this.formulaires.group({
    nouveau: [
      '',
      [Validators.required, Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).{10,64}$/)],
    ],
  });

  protected seConnecter(): void {
    if (this.envoi() || this.connexion.invalid) {
      return;
    }
    const { telephone, motDePasse } = this.connexion.getRawValue();
    this.demarrer();
    this.api.connecter(telephone, motDePasse).subscribe({
      next: (connecte) => this.entrer(connecte),
      error: (erreur: HttpErrorResponse) => this.expliquer(erreur),
    });
  }

  protected changer(): void {
    if (this.envoi() || this.changement.invalid) {
      return;
    }
    const { telephone, motDePasse } = this.connexion.getRawValue();
    const { nouveau } = this.changement.getRawValue();
    this.demarrer();
    this.api
      .changerMotDePasse(this.jetonProvisoire(), motDePasse, nouveau)
      .pipe(switchMap(() => this.api.connecter(telephone, nouveau)))
      .subscribe({
        next: (connecte) => this.entrer(connecte),
        error: (erreur: HttpErrorResponse) => this.expliquer(erreur),
      });
  }

  private entrer(connecte: Connecte): void {
    this.envoi.set(false);
    if (connecte.role !== 'COMMERCANT') {
      this.erreur.set('Ce compte n’est pas un compte commerçant.');
      return;
    }
    if (connecte.passwordChangeRequired) {
      this.jetonProvisoire.set(connecte.accessToken);
      return;
    }
    this.session.ouvrir(connecte.accessToken, connecte.expiresIn);
    void this.router.navigateByUrl('/ventes');
  }

  private demarrer(): void {
    this.envoi.set(true);
    this.erreur.set('');
  }

  private expliquer(erreur: HttpErrorResponse): void {
    this.envoi.set(false);
    this.erreur.set(
      MESSAGES[erreur.error?.code] ?? 'Le service ne répond pas. Réessayez dans un instant.',
    );
  }
}
