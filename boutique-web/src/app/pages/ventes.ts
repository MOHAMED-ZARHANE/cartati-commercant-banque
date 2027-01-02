import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { Observable, Subscription } from 'rxjs';

import { DirhamsPipe } from '../dirhams.pipe';
import { CommercantApi, DemandeRemboursement, PageVentes, Vente } from '../services/commercant-api';
import { RemboursementForm } from './remboursement';

const PAR_PAGE = 20;
const ACTUALISER_APRES = 5000;

const ETATS: Record<Vente['status'], string> = {
  EN_ATTENTE: 'En attente de la banque',
  AUTORISEE: 'À encaisser',
  REFUSEE: 'Refusée',
  ANNULEE: 'Annulée',
  CAPTUREE: 'Encaissée',
  REMBOURSEE: 'Remboursée',
};

const RAISONS_REFUS: Record<string, string> = {
  SOLDE_INSUFFISANT: 'Solde insuffisant',
  CARTE_BLOQUEE: 'Carte bloquée',
  CARTE_EXPIREE: 'Carte expirée',
  PLAFOND_DEPASSE: 'Plafond dépassé',
  OTP_INVALIDE: 'Code de validation faux ou expiré',
  SUSPICION_FRAUDE: 'Suspicion de fraude',
  BANQUE_INDISPONIBLE: 'Banque indisponible',
  CARTE_INVALIDE: 'Carte invalide',
};

/** Les ventes du commerçant : les voir, les encaisser, les annuler ou les rembourser. */
@Component({
  selector: 'app-ventes',
  imports: [DatePipe, DirhamsPipe, RemboursementForm],
  templateUrl: './ventes.html',
  styleUrl: './ventes.css',
})
export class VentesPage implements OnInit, OnDestroy {
  private readonly api = inject(CommercantApi);

  protected readonly page = signal(0);
  protected readonly ventes = signal<PageVentes | null>(null);
  protected readonly nombreDePages = computed(() =>
    Math.ceil((this.ventes()?.totalElements ?? 0) / PAR_PAGE),
  );
  protected readonly envoi = signal(false);
  /** La vente dont on demande « êtes-vous sûr ? ». */
  protected readonly aAnnuler = signal('');
  /** La vente dont le formulaire de remboursement est ouvert. */
  protected readonly aRembourser = signal('');
  protected readonly erreurListe = signal('');
  protected readonly erreurAction = signal('');

  private lecture?: Subscription;
  private minuterie?: ReturnType<typeof setTimeout>;

  ngOnInit(): void {
    this.charger();
  }

  ngOnDestroy(): void {
    this.arreterLecture();
  }

  protected ouvrirPage(page: number): void {
    this.page.set(page);
    this.erreurAction.set('');
    this.aAnnuler.set('');
    this.aRembourser.set('');
    this.charger();
  }

  protected encaisser(vente: Vente): void {
    this.agir(this.api.encaisser(vente.transactionId));
  }

  protected annuler(vente: Vente): void {
    this.agir(this.api.annuler(vente.transactionId));
  }

  protected rembourser(vente: Vente, demande: DemandeRemboursement): void {
    this.agir(this.api.rembourser(vente.transactionId, demande));
  }

  /** Ce qui peut encore être rendu. Un remboursement en attente compte, car il sera peut-être fait. */
  protected reste(vente: Vente): number {
    const demande = (vente.refunds ?? [])
      .filter((r) => r.status !== 'REFUSE')
      .reduce((somme, r) => somme + r.amount, 0);
    return vente.status === 'CAPTUREE' ? vente.amount - demande : 0;
  }

  protected etat(vente: Vente): string {
    if (vente.pendingAction) {
      return vente.pendingAction === 'ENCAISSEMENT'
        ? 'Encaissement en cours'
        : 'Annulation en cours';
    }
    if (vente.status === 'CAPTUREE' && vente.refundedTotal > 0) {
      return 'Remboursée en partie';
    }
    return ETATS[vente.status];
  }

  protected raison(vente: Vente): string {
    return RAISONS_REFUS[vente.refusalCode ?? ''] ?? 'Raison inconnue';
  }

  private charger(): void {
    this.arreterLecture();
    this.lecture = this.api.listerVentes(this.page(), PAR_PAGE).subscribe({
      next: (ventes) => {
        this.ventes.set(ventes);
        this.erreurListe.set('');
        // Une réponse est encore attendue : la liste se met à jour toute seule
        if (ventes.content.some(attendUneReponse)) {
          this.minuterie = setTimeout(() => this.charger(), ACTUALISER_APRES);
        }
      },
      error: (erreur: HttpErrorResponse) => {
        if (erreur.status === 403) {
          this.erreurListe.set('Aucun commerce n’est lié à ce compte. Contactez l’administrateur.');
          return;
        }
        this.erreurListe.set('Le service ne répond pas. La page réessaie toute seule.');
        this.minuterie = setTimeout(() => this.charger(), ACTUALISER_APRES);
      },
    });
  }

  private agir(demande: Observable<Vente>): void {
    if (this.envoi()) {
      return;
    }
    // Une liste demandée avant le clic montrerait l'ancien état
    this.arreterLecture();
    this.envoi.set(true);
    this.erreurAction.set('');
    demande.subscribe({
      next: () => this.finir(),
      error: (erreur: HttpErrorResponse) => {
        this.erreurAction.set(
          erreur.status === 409
            ? 'Cette vente a changé entre-temps. Voici son état actuel.'
            : erreur.status === 422
              ? 'Le montant dépasse ce qui reste à rembourser.'
              : 'Pas de réponse. Regardez l’état de la vente avant de recommencer.',
        );
        this.finir();
      },
    });
  }

  private finir(): void {
    this.envoi.set(false);
    this.aAnnuler.set('');
    this.aRembourser.set('');
    this.charger();
  }

  private arreterLecture(): void {
    this.lecture?.unsubscribe();
    clearTimeout(this.minuterie);
  }
}

/** L'état peut encore changer sans action du commerçant. */
function attendUneReponse(vente: Vente): boolean {
  return (
    vente.status === 'EN_ATTENTE' ||
    !!vente.pendingAction ||
    (vente.refunds ?? []).some((r) => r.status === 'EN_ATTENTE')
  );
}
