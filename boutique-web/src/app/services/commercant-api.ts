import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { Paiement } from './boutique-api';

// Les mêmes noms que dans contracts/acquirer-api.yaml et contracts/auth-api.yaml.

export interface Connecte {
  role: string;
  /** Vrai à la première connexion : le mot de passe donné par l'administrateur est provisoire. */
  passwordChangeRequired: boolean;
  accessToken: string;
  /** En secondes. */
  expiresIn: number;
}

export interface Remboursement {
  refundId: string;
  amount: number;
  status: 'EN_ATTENTE' | 'EFFECTUE' | 'REFUSE';
  requestedAt: string;
}

export type DemandeRemboursement = Pick<Remboursement, 'refundId' | 'amount'>;

export interface Vente {
  transactionId: string;
  createdAt: string;
  status: Paiement['status'];
  refusalCode?: string;
  amount: number;
  /** Seulement les remboursements confirmés. */
  refundedTotal: number;
  /** Tous les remboursements demandés. */
  refunds?: Remboursement[];
  maskedPan?: string;
  clearingDate?: string;
  /** Demande déjà faite, que le switch n'a pas encore confirmée. */
  pendingAction?: 'ENCAISSEMENT' | 'ANNULATION';
}

export interface PageVentes {
  content: Vente[];
  totalElements: number;
}

/** Les appels de l'espace commerçant, par la gateway. Le jeton est ajouté par jetonInterceptor. */
@Injectable({ providedIn: 'root' })
export class CommercantApi {
  private readonly http = inject(HttpClient);

  connecter(phoneNumber: string, password: string): Observable<Connecte> {
    return this.http.post<Connecte>('/api/auth/login', { phoneNumber, password });
  }

  /** Avec un mot de passe provisoire, le jeton reçu ne permet que cette demande. */
  changerMotDePasse(jeton: string, currentPassword: string, newPassword: string): Observable<void> {
    return this.http.post<void>(
      '/api/auth/change-password',
      { currentPassword, newPassword },
      { headers: { Authorization: `Bearer ${jeton}` } },
    );
  }

  listerVentes(page: number, size: number): Observable<PageVentes> {
    return this.http.get<PageVentes>('/api/merchants/me/payments', { params: { page, size } });
  }

  encaisser(transactionId: string): Observable<Vente> {
    return this.agir(transactionId, 'capture', {});
  }

  annuler(transactionId: string): Observable<Vente> {
    return this.agir(transactionId, 'cancel', {});
  }

  rembourser(transactionId: string, demande: DemandeRemboursement): Observable<Vente> {
    return this.agir(transactionId, 'refunds', demande);
  }

  private agir(transactionId: string, action: string, contenu: object): Observable<Vente> {
    return this.http.post<Vente>(
      `/api/merchants/me/payments/${encodeURIComponent(transactionId)}/${action}`,
      contenu,
    );
  }
}
