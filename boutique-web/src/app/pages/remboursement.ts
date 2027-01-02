import { Component, OnInit, computed, input, output, signal } from '@angular/core';

import { enCentimes, enDirhams } from '../dirhams';
import { DirhamsPipe } from '../dirhams.pipe';
import { DemandeRemboursement } from '../services/commercant-api';

/** Le petit formulaire sous une vente encaissée. Il propose d'abord de rendre tout ce qui reste. */
@Component({
  selector: 'app-remboursement',
  imports: [DirhamsPipe],
  template: `
    <form (submit)="$event.preventDefault(); envoyer()">
      <label [for]="id">Montant à rembourser, en dirhams</label>
      <div class="ligne">
        <input
          [id]="id"
          inputmode="decimal"
          autocomplete="off"
          maxlength="10"
          [value]="texte()"
          (input)="texte.set($any($event.target).value)"
          [attr.aria-invalid]="centimes() === null"
          [attr.aria-describedby]="id + '-aide'"
        />
        <button type="submit" class="principal" [disabled]="envoi() || centimes() === null">
          Rembourser {{ centimes() === null ? '' : (centimes()! | dirhams) }}
        </button>
        <button type="button" [disabled]="envoi()" (click)="ferme.emit()">Fermer</button>
      </div>
      <p class="aide" [id]="id + '-aide'">Il reste {{ reste() | dirhams }} à rembourser.</p>
    </form>
  `,
  styleUrl: './remboursement.css',
})
export class RemboursementForm implements OnInit {
  /** Ce qui peut encore être rendu, en centimes. */
  readonly reste = input.required<number>();
  readonly envoi = input(false);
  readonly demande = output<DemandeRemboursement>();
  readonly ferme = output();

  /** Créé une seule fois par formulaire : un double clic envoie deux fois le même, le service le reconnaît. */
  protected readonly id = crypto.randomUUID();
  protected readonly texte = signal('');
  /** Vide si le montant est mal écrit, nul ou trop grand. */
  protected readonly centimes = computed(() => {
    const centimes = enCentimes(this.texte());
    return centimes !== null && centimes > 0 && centimes <= this.reste() ? centimes : null;
  });

  ngOnInit(): void {
    this.texte.set(enDirhams(this.reste()));
  }

  protected envoyer(): void {
    const amount = this.centimes();
    if (amount !== null && !this.envoi()) {
      this.demande.emit({ refundId: this.id, amount });
    }
  }
}
