import { Component, input } from '@angular/core';

@Component({
  selector: 'app-resultat',
  template: `
    <h1>Résultat du paiement</h1>
    <p>Paiement : {{ transactionId() }}</p>
  `,
})
export class ResultatPage {
  /** Vient de l'adresse /paiement/:transactionId */
  readonly transactionId = input.required<string>();
}
