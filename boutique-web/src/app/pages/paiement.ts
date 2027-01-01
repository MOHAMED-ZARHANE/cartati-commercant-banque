import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, input, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { DirhamsPipe } from '../dirhams.pipe';
import { BoutiqueApi, Commande, Paiement } from '../services/boutique-api';

@Component({
  selector: 'app-paiement',
  imports: [DirhamsPipe, ReactiveFormsModule, RouterLink],
  templateUrl: './paiement.html',
  styleUrl: './paiement.css',
})
export class PaiementPage implements OnInit {
  private readonly api = inject(BoutiqueApi);
  private readonly router = inject(Router);

  /** Vient de l'adresse /commande/:orderId */
  readonly orderId = input.required<string>();

  protected readonly commande = signal<Commande | null>(null);
  protected readonly introuvable = signal(false);
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);
  protected readonly paiementOtp = signal<Paiement | null>(null);
  protected readonly confirmationEnvoyee = signal(false);

  protected readonly formulaire = inject(NonNullableFormBuilder).group({
    // 16 chiffres, avec ou sans espaces
    numero: ['', [Validators.required, Validators.pattern(/^\s*(\d\s?){16}\s*$/)]],
    expiration: ['', [Validators.required, Validators.pattern(/^(0[1-9]|1[0-2])\/\d{2}$/)]],
    cvv: ['', [Validators.required, Validators.pattern(/^\d{3}$/)]],
  });

  ngOnInit(): void {
    this.api.lireCommande(this.orderId()).subscribe({
      next: (commande) => this.commande.set(commande),
      error: (e: HttpErrorResponse) => {
        if (e.status === 404 || e.status === 400) {
          this.introuvable.set(true);
        } else {
          this.erreur.set('La boutique ne répond pas. Réessayez plus tard.');
        }
      },
    });
  }

  protected invalide(champ: 'numero' | 'expiration' | 'cvv'): boolean {
    const controle = this.formulaire.controls[champ];
    return controle.touched && controle.invalid;
  }

  /** 9999010000000011 devient 9999 0100 0000 0011 */
  protected grouperChiffres(): void {
    const { numero } = this.formulaire.controls;
    const chiffres = numero.value.replace(/\D/g, '').slice(0, 16);
    numero.setValue(chiffres.replace(/(\d{4})(?=\d)/g, '$1 '));
  }

  /** 0529 devient 05/29 */
  protected ajouterBarre(): void {
    const { expiration } = this.formulaire.controls;
    const chiffres = expiration.value.replace(/\D/g, '').slice(0, 4);
    expiration.setValue(chiffres.replace(/^(\d{2})(\d)/, '$1/$2'));
  }

  protected payer(): void {
    // Un double clic n'envoie qu'une seule demande
    if (this.envoi() || this.formulaire.invalid) {
      return;
    }
    const { numero, expiration, cvv } = this.formulaire.getRawValue();
    const [mois, annee] = expiration.split('/');
    const carte = { pan: numero.replace(/\s/g, ''), expiry: `20${annee}-${mois}`, cvv };

    this.envoi.set(true);
    this.erreur.set('');
    // La carte ne reste pas dans la page une fois envoyée
    this.formulaire.reset();

    this.api.payer(this.orderId(), carte).subscribe({
      next: (paiement) => {
        if (paiement.status === 'EN_ATTENTE' && paiement.otpUrl) {
          this.paiementOtp.set(paiement);
          this.envoi.set(false);
        } else {
          void this.router.navigate(['/paiement', paiement.transactionId], { replaceUrl: true });
        }
      },
      error: (e: HttpErrorResponse) => {
        this.erreur.set(
          e.status === 400
            ? 'Les informations de la carte sont incorrectes.'
            : 'Pas de réponse. Vous pouvez réessayer, la commande ne sera pas payée deux fois.',
        );
        this.envoi.set(false);
      },
    });
  }

  protected confirmerOtp(): void {
    const paiement = this.paiementOtp();
    if (!paiement || this.confirmationEnvoyee()) {
      return;
    }

    // L'appel peut aboutir même si la réponse réseau se perd : ne jamais le renvoyer par double clic.
    this.confirmationEnvoyee.set(true);
    this.erreur.set('');
    this.api.confirmerPaiement(paiement.transactionId).subscribe({
      next: () => void this.router.navigate(['/paiement', paiement.transactionId], { replaceUrl: true }),
      error: () => {
        this.erreur.set('La confirmation n’a pas abouti. Réessayez; si la première demande a été reçue, le serveur ne renverra pas une deuxième autorisation.');
        // Le serveur rend /confirm idempotent : réessayer est sûr si la première réponse s’est perdue.
        this.confirmationEnvoyee.set(false);
      },
    });
  }
}
