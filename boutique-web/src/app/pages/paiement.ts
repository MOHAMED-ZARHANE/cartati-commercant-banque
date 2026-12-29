import { Component, input } from '@angular/core';

@Component({
  selector: 'app-paiement',
  template: `
    <h1>Paiement</h1>
    <p>Commande : {{ orderId() }}</p>
  `,
})
export class PaiementPage {
  /** Vient de l'adresse /commande/:orderId */
  readonly orderId = input.required<string>();
}
