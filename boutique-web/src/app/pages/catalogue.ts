import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { DirhamsPipe } from '../dirhams.pipe';
import { BoutiqueApi, Produit } from '../services/boutique-api';

const QUANTITE_MAX = 20;

@Component({
  selector: 'app-catalogue',
  imports: [DirhamsPipe],
  template: `
    <h1>Nos produits</h1>

    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }

    @if (produits(); as liste) {
      <ul class="produits">
        @for (produit of liste; track produit.id) {
          <li class="carte">
            <h2>{{ produit.name }}</h2>
            <p>{{ produit.description }}</p>
            <p class="prix">{{ produit.price | dirhams }}</p>
            <div class="quantite">
              <button
                type="button"
                [attr.aria-label]="'Retirer ' + produit.name"
                [disabled]="quantite(produit) === 0"
                (click)="changer(produit, -1)"
              >
                −
              </button>
              <span>{{ quantite(produit) }}</span>
              <button
                type="button"
                [attr.aria-label]="'Ajouter ' + produit.name"
                [disabled]="quantite(produit) === max"
                (click)="changer(produit, 1)"
              >
                +
              </button>
            </div>
          </li>
        } @empty {
          <li>Aucun produit pour le moment.</li>
        }
      </ul>

      <div class="panier">
        <span
          >Total : <strong>{{ total() | dirhams }}</strong></span
        >
        <button
          type="button"
          class="principal"
          [disabled]="total() === 0 || envoi()"
          (click)="commander()"
        >
          Commander
        </button>
      </div>
    } @else if (!erreur()) {
      <p>Chargement…</p>
    }
  `,
  styleUrl: './catalogue.css',
})
export class CataloguePage implements OnInit {
  private readonly api = inject(BoutiqueApi);
  private readonly router = inject(Router);

  protected readonly max = QUANTITE_MAX;
  protected readonly produits = signal<Produit[] | null>(null);
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);
  private readonly quantites = signal<Record<string, number>>({});

  /** Pour l'affichage seulement. Le vrai total est calculé par le service. */
  protected readonly total = computed(() =>
    (this.produits() ?? []).reduce((somme, p) => somme + p.price * this.quantite(p), 0),
  );

  ngOnInit(): void {
    this.api.listerProduits().subscribe({
      next: (produits) => this.produits.set(produits),
      error: () => this.erreur.set('La boutique ne répond pas. Réessayez plus tard.'),
    });
  }

  protected quantite(produit: Produit): number {
    return this.quantites()[produit.id] ?? 0;
  }

  protected changer(produit: Produit, difference: number): void {
    this.quantites.update((q) => ({ ...q, [produit.id]: this.quantite(produit) + difference }));
  }

  protected commander(): void {
    const lignes = Object.entries(this.quantites())
      .filter(([, quantity]) => quantity > 0)
      .map(([productId, quantity]) => ({ productId, quantity }));

    this.envoi.set(true);
    this.erreur.set('');
    this.api.creerCommande(lignes).subscribe({
      next: (commande) => this.router.navigate(['/commande', commande.id]),
      error: () => {
        this.erreur.set("La commande n'est pas passée. Réessayez.");
        this.envoi.set(false);
      },
    });
  }
}
