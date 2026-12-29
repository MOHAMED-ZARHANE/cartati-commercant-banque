import { Component, OnDestroy, OnInit, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

type StatutPaiement = 'AUTORISEE' | 'CAPTUREE' | 'REFUSEE' | 'EN_ATTENTE' | 'ANNULEE';

interface Paiement {
  transactionId: string;
  orderId: string;
  status: StatutPaiement;
  amount: number;
  maskedPan?: string;
  authorizationCode?: string;
  refusalCode?: string;
}

// Changer le statut ici pour vérifier manuellement les quatre affichages.
// Quand CFL-35 sera disponible dans main, cette fausse donnée sera remplacée par le GET du contrat.
const FAUX_PAIEMENT: Paiement = {
  transactionId: '7f3a1c52-2f0e-4b6d-9f57-0c1f5a4e8d21',
  orderId: '5c8f7a10-3b1e-4f0a-8d4c-2a6b9e1f7d33',
  status: 'AUTORISEE',
  amount: 19990,
  maskedPan: '999901******0011',
  authorizationCode: 'A1B2C3',
};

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

@Component({
  selector: 'app-resultat',
  imports: [RouterLink],
  template: `
    <h1>Résultat du paiement</h1>

    @if (paiement(); as paiement) {
      <section class="carte-resultat" aria-live="polite" [attr.aria-busy]="paiement.status === 'EN_ATTENTE'">
        @if (paiement.status === 'AUTORISEE' || paiement.status === 'CAPTUREE') {
          <p class="etiquette accepte">Paiement accepté</p>
          <p>Votre paiement a été accepté.</p>
          <dl>
            <div><dt>Montant</dt><dd>{{ formaterMontant(paiement.amount) }}</dd></div>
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
        } @else {
          <p class="etiquette annule">Paiement annulé</p>
          <p>Vous n’êtes pas débité.</p>
          <a class="bouton" [routerLink]="['/commande', paiement.orderId]">Réessayer</a>
        }

        <p class="reference">Référence : {{ paiement.transactionId }}</p>
      </section>
    }
  `,
  styleUrl: './resultat.css',
})
export class ResultatPage implements OnInit, OnDestroy {
  /** Vient de l’adresse /paiement/:transactionId. */
  readonly transactionId = input.required<string>();
  readonly paiement = signal<Paiement | null>(null);

  private pollingTimer: ReturnType<typeof setInterval> | null = null;

  ngOnInit(): void {
    this.chargerPaiement();
  }

  ngOnDestroy(): void {
    this.arreterPolling();
  }

  formaterMontant(centimes: number): string {
    return new Intl.NumberFormat('fr-MA', { style: 'currency', currency: 'MAD' }).format(centimes / 100);
  }

  phraseRefus(code?: string): string {
    return (code && PHRASES_REFUS[code]) || 'Le paiement n’a pas été accepté. Réessayez plus tard.';
  }

  private chargerPaiement(): void {
    // Donnée de démonstration pour CFL-37. Elle ne contient jamais de numéro de carte complet.
    const paiement = { ...FAUX_PAIEMENT, transactionId: this.transactionId() };
    this.paiement.set(paiement);

    if (paiement.status === 'EN_ATTENTE') {
      if (this.pollingTimer === null) {
        this.pollingTimer = setInterval(() => this.chargerPaiement(), 5000);
      }
    } else {
      this.arreterPolling();
    }
  }

  private arreterPolling(): void {
    if (this.pollingTimer !== null) {
      clearInterval(this.pollingTimer);
      this.pollingTimer = null;
    }
  }
}
