import { Routes } from '@angular/router';

import { CataloguePage } from './pages/catalogue';
import { ConnexionPage } from './pages/connexion';
import { PaiementPage } from './pages/paiement';
import { ResultatPage } from './pages/resultat';
import { VentesPage } from './pages/ventes';
import { commercantConnecte } from './services/session';

export const routes: Routes = [
  { path: '', component: CataloguePage, title: 'Boutique Maroua' },
  { path: 'commande/:orderId', component: PaiementPage, title: 'Paiement' },
  { path: 'paiement/:transactionId', component: ResultatPage, title: 'Résultat du paiement' },
  { path: 'connexion', component: ConnexionPage, title: 'Espace commerçant' },
  {
    path: 'ventes',
    component: VentesPage,
    title: 'Mes ventes',
    canActivate: [commercantConnecte],
  },
  { path: '**', redirectTo: '' },
];
