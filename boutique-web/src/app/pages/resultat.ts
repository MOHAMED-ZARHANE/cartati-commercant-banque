import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnDestroy, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EMPTY, Observable, Subscription, catchError, expand, of, switchMap, tap, timer } from 'rxjs';

import { DirhamsPipe } from '../dirhams.pipe';
import { BoutiqueApi, Paiement } from '../services/boutique-api';

const PHRASES_REFUS: Record<string, string> = {
  SOLDE_INSUFFISANT: 'Le solde du compte est insuffisant.',
  CARTE_BLOQUEE: 'Cette carte est bloquée. Contactez votre banque.',
  CARTE_EXPIREE: 'Cette carte est expirée.',
  PLAFOND_DEPASSE: 'Le plafond de la carte est dépassé.',
  OTP_INVALIDE: 'Le code de validation est faux, expiré ou absent.',
  SUSPICION_FRAUDE: 'Paiement bloqué par sécurité. Contactez votre banque.',
  BANQUE_INDISPONIBLE: 'La banque ne répond pas. Réessayez plus tard.',
  CARTE_INVALIDE: 'Numéro, date ou code de sécurité incorrect.',
};

const TYPES_CARTES_DEMO: Record<string, string> = {
  '999901': 'Classique',
  '999902': 'Prépayée',
  '999903': 'Virtuelle',
};

@Component({
  selector: 'app-resultat',
  imports: [DirhamsPipe, RouterLink],
  template: `
    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }

    @if (paiement(); as paiement) {
      <section class="carte" aria-live="polite" [attr.aria-busy]="paiement.status === 'EN_ATTENTE'">
        @if (paiement.status === 'AUTORISEE' || paiement.status === 'CAPTUREE') {
          <h1 class="accepte">Paiement accepté</h1>
          <p>Votre paiement a été accepté.</p>
        } @else if (paiement.status === 'REFUSEE') {
          <h1 class="refuse">Paiement refusé</h1>
          <p>{{ phraseRefus(paiement.refusalCode) }}</p>
          <a class="bouton" [routerLink]="['/commande', paiement.orderId]">Réessayer</a>
        } @else if (paiement.status === 'EN_ATTENTE') {
          <h1 class="attente">Paiement en attente</h1>
          <p>Ne payez pas une deuxième fois.</p>
          <p class="discret">La page vérifie automatiquement le statut du paiement.</p>
        } @else if (paiement.status === 'ANNULEE') {
          <h1 class="refuse">Paiement annulé</h1>
          <p>Vous n’êtes pas débité.</p>
          <a class="bouton" [routerLink]="['/commande', paiement.orderId]">Réessayer</a>
        } @else {
          <h1>Paiement remboursé</h1>
          <p>Le montant de ce paiement a été remboursé.</p>
        }

        <dl>
          <dt>Montant</dt>
          <dd>{{ paiement.amount | dirhams }}</dd>
          <dt>Carte</dt>
          <dd>{{ paiement.maskedPan || 'Non communiquée' }}</dd>
          @if (typeCarte(paiement.maskedPan); as type) {
            <dt>Type de carte</dt>
            <dd>{{ type }}</dd>
          }
          @if (paiement.authorizationCode) {
            <dt>Autorisation</dt>
            <dd>{{ paiement.authorizationCode }}</dd>
          }
          <dt>Transaction</dt>
          <dd class="reference">{{ paiement.transactionId }}</dd>
        </dl>
        <a routerLink="/">Retour à la boutique</a>
      </section>
    } @else if (!erreur()) {
      <p>{{ retour() ? 'Vérification auprès de la banque…' : 'Chargement du paiement…' }}</p>
    }
  `,
  styleUrl: './resultat.css',
})
export class ResultatPage implements OnInit, OnDestroy {
  /** Vient de l’adresse /paiement/:transactionId. */
  readonly transactionId = input.required<string>();
  /** La banque ajoute ?retour=1 à l’adresse quand elle ramène le client ici après son code. */
  readonly retour = input<string>();
  readonly paiement = signal<Paiement | null>(null);
  readonly erreur = signal('');

  private abonnement: Subscription | null = null;
  /** Vrai tant que le serveur n’a pas reçu notre confirmation. La renvoyer est sûr : il ne débite qu’une fois. */
  private aConfirmer = false;
  private readonly api = inject(BoutiqueApi);

  ngOnInit(): void {
    const transactionId = this.transactionId();
    this.aConfirmer = !!this.retour();
    this.abonnement = this.lirePaiement(transactionId)
      .pipe(
        expand((paiement) => {
          if (paiement === undefined || (paiement !== null && paiement.status !== 'EN_ATTENTE')) {
            return EMPTY;
          }
          // Attendre 5 secondes après la fin de la réponse : une requête lente n’est jamais annulée.
          return timer(5000).pipe(switchMap(() => this.lirePaiement(transactionId)));
        }),
      )
      .subscribe({
        next: (paiement) => {
          if (paiement !== null && paiement !== undefined) {
            this.paiement.set(paiement);
            this.erreur.set('');
          }
        },
      });
  }

  private lirePaiement(transactionId: string): Observable<Paiement | null | undefined> {
    const appel = this.aConfirmer
      ? this.api.confirmerPaiement(transactionId)
      : this.api.lirePaiement(transactionId);
    return appel.pipe(
      tap(() => (this.aConfirmer = false)),
      catchError((erreur: unknown) => {
        if (this.aConfirmer && erreur instanceof HttpErrorResponse && erreur.status === 409) {
          // La banque n’a pas demandé de code pour ce paiement : il n’y a rien à confirmer.
          this.aConfirmer = false;
          return this.lirePaiement(transactionId);
        }
        if (erreur instanceof HttpErrorResponse && erreur.status === 404) {
          this.erreur.set('Paiement introuvable. Vérifiez le lien ou recommencez le paiement.');
          return of(undefined);
        }
        this.erreur.set('Connexion interrompue. Je continue à vérifier le paiement automatiquement.');
        return of(null);
      }),
    );
  }

  ngOnDestroy(): void {
    this.abonnement?.unsubscribe();
  }

  phraseRefus(code?: string): string {
    return (code && PHRASES_REFUS[code]) || 'Le paiement n’a pas été accepté. Réessayez plus tard.';
  }

  typeCarte(numeroMasque?: string): string | undefined {
    return numeroMasque ? TYPES_CARTES_DEMO[numeroMasque.slice(0, 6)] : undefined;
  }
}
