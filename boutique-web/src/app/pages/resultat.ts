import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnDestroy, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EMPTY, Observable, Subscription, catchError, expand, of, switchMap, timer } from 'rxjs';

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
    <h1>Résultat du paiement</h1>

    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }

    @if (paiement(); as paiement) {
      <section class="carte-resultat" aria-live="polite" [attr.aria-busy]="paiement.status === 'EN_ATTENTE'">
        @if (paiement.status === 'AUTORISEE' || paiement.status === 'CAPTUREE') {
          <p class="etiquette accepte">Paiement accepté</p>
          <p>Votre paiement a été accepté.</p>
          <dl>
            <div><dt>Montant</dt><dd>{{ paiement.amount | dirhams }}</dd></div>
            <div><dt>Carte</dt><dd>{{ paiement.maskedPan || 'Non communiquée' }}</dd></div>
            <div><dt>Code d’autorisation</dt><dd>{{ paiement.authorizationCode || 'Non communiqué' }}</dd></div>
          </dl>
        } @else if (paiement.status === 'REFUSEE') {
          <p class="etiquette refuse">Paiement refusé</p>
          <p>{{ phraseRefus(paiement.refusalCode) }}</p>
          <a class="bouton" [routerLink]="['/commande', paiement.orderId]">Réessayer</a>
        } @else if (paiement.status === 'EN_ATTENTE') {
          <p class="etiquette attente">Paiement en attente</p>
          <p>Ne payez pas une deuxième fois.</p>
          <p class="secondaire">La page vérifie automatiquement le statut du paiement.</p>
        } @else if (paiement.status === 'ANNULEE') {
          <p class="etiquette annule">Paiement annulé</p>
          <p>Vous n’êtes pas débité.</p>
          <a class="bouton" [routerLink]="['/commande', paiement.orderId]">Réessayer</a>
        } @else {
          <p class="etiquette rembourse">Paiement remboursé</p>
          <p>Le montant de ce paiement a été remboursé.</p>
        }

        @if (typeCarte(paiement.maskedPan); as type) {
          <p>Type de carte : {{ type }}</p>
        }
        <p class="reference">Référence : {{ paiement.transactionId }}</p>
      </section>
    } @else if (!erreur()) {
      <p>Chargement du paiement…</p>
    }
  `,
  styleUrl: './resultat.css',
})
export class ResultatPage implements OnInit, OnDestroy {
  /** Vient de l’adresse /paiement/:transactionId. */
  readonly transactionId = input.required<string>();
  readonly paiement = signal<Paiement | null>(null);
  readonly erreur = signal('');

  private abonnement: Subscription | null = null;
  private readonly api = inject(BoutiqueApi);

  ngOnInit(): void {
    const transactionId = this.transactionId();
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
    return this.api.lirePaiement(transactionId).pipe(
      catchError((erreur: unknown) => {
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
