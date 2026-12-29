import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

// Les mêmes noms que dans contracts/acquirer-api.yaml. Tous les montants sont en centimes.

export interface Produit {
  id: string;
  name: string;
  description: string;
  price: number;
}

export interface LigneCommande {
  productId: string;
  quantity: number;
}

export interface Commande {
  id: string;
  lines: { productName: string; unitPrice: number; quantity: number }[];
  total: number;
}

export interface Carte {
  pan: string;
  expiry: string;
  cvv: string;
}

export interface Paiement {
  transactionId: string;
  orderId: string;
  status: 'EN_ATTENTE' | 'AUTORISEE' | 'REFUSEE' | 'ANNULEE' | 'CAPTUREE' | 'REMBOURSEE';
  refusalCode?: string;
  amount: number;
  maskedPan?: string;
  authorizationCode?: string;
  otpUrl?: string;
  updatedAt: string;
}

/** Les appels au service acquéreur, par la gateway. */
@Injectable({ providedIn: 'root' })
export class BoutiqueApi {
  private readonly http = inject(HttpClient);

  listerProduits(): Observable<Produit[]> {
    return this.http.get<Produit[]>('/api/shop/products');
  }

  creerCommande(lines: LigneCommande[]): Observable<Commande> {
    return this.http.post<Commande>('/api/shop/orders', { lines });
  }

  lireCommande(orderId: string): Observable<Commande> {
    return this.http.get<Commande>(`/api/shop/orders/${encodeURIComponent(orderId)}`);
  }

  payer(orderId: string, carte: Carte): Observable<Paiement> {
    return this.http.post<Paiement>(
      `/api/shop/orders/${encodeURIComponent(orderId)}/payments`,
      carte,
    );
  }

  lirePaiement(transactionId: string): Observable<Paiement> {
    return this.http.get<Paiement>(`/api/shop/payments/${encodeURIComponent(transactionId)}`);
  }

  confirmerPaiement(transactionId: string): Observable<Paiement> {
    return this.http.post<Paiement>(
      `/api/shop/payments/${encodeURIComponent(transactionId)}/confirm`,
      {},
    );
  }
}
