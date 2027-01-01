import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { DirhamsPipe } from '../dirhams.pipe';
import { BoutiqueApi, Produit } from '../services/boutique-api';

const QUANTITE_MAX = 20;

/** La place de chaque produit dans l'image. Par nom, car les id changent d'une base à l'autre. */
const PHOTOS: Record<string, string> = {
  'Théière en laiton': 'theiere',
  'Verres à thé': 'verres',
  'Coussin berbère': 'coussin',
  'Tajine en terre cuite': 'tajine',
  "Huile d'argan": 'argan',
};

@Component({
  selector: 'app-catalogue',
  imports: [DirhamsPipe],
  templateUrl: './catalogue.html',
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

  protected readonly lignes = computed(() =>
    (this.produits() ?? [])
      .map((produit) => ({ produit, quantite: this.quantite(produit) }))
      .filter((ligne) => ligne.quantite > 0),
  );

  /** Pour l'affichage seulement. Le vrai total est calculé par le service. */
  protected readonly total = computed(() =>
    this.lignes().reduce((somme, l) => somme + l.produit.price * l.quantite, 0),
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

  protected photo(produit: Produit): string | null {
    return PHOTOS[produit.name] ?? null;
  }

  protected commander(): void {
    const lignes = this.lignes().map((l) => ({ productId: l.produit.id, quantity: l.quantite }));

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
