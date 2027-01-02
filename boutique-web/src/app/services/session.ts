import { Injectable, computed, inject, signal } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

interface Connexion {
  jeton: string;
  /** En millisecondes, comme Date.now(). */
  expireA: number;
}

const CLE = 'commercant';

/**
 * Le commerçant connecté. Le jeton est dans sessionStorage : il disparaît quand on ferme l'onglet.
 * Cacher un écran ne protège rien : c'est le service qui vérifie le jeton à chaque demande.
 */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly connexion = signal<Connexion | null>(lire());

  readonly ouverte = computed(() => this.connexion() !== null);

  /** Vide si personne n'est connecté, ou si le jeton a expiré. */
  jeton(): string | null {
    const connexion = this.connexion();
    if (connexion && connexion.expireA <= Date.now()) {
      this.fermer();
      return null;
    }
    return connexion?.jeton ?? null;
  }

  ouvrir(jeton: string, dureeEnSecondes: number): void {
    const connexion = { jeton, expireA: Date.now() + dureeEnSecondes * 1000 };
    sessionStorage.setItem(CLE, JSON.stringify(connexion));
    this.connexion.set(connexion);
  }

  fermer(): void {
    sessionStorage.removeItem(CLE);
    this.connexion.set(null);
  }
}

function lire(): Connexion | null {
  try {
    return JSON.parse(sessionStorage.getItem(CLE) ?? 'null') as Connexion | null;
  } catch {
    return null;
  }
}

/** Sans connexion, la page des ventes envoie vers la page de connexion. */
export const commercantConnecte: CanActivateFn = () =>
  inject(Session).jeton() !== null || inject(Router).parseUrl('/connexion');
