import { Routes } from '@angular/router';

import { CataloguePage } from './pages/catalogue';
import { PaiementPage } from './pages/paiement';
import { ResultatPage } from './pages/resultat';

export const routes: Routes = [
  { path: '', component: CataloguePage, title: 'Boutique Maroua' },
  { path: 'commande/:orderId', component: PaiementPage, title: 'Paiement' },
  { path: 'paiement/:transactionId', component: ResultatPage, title: 'Résultat du paiement' },
  { path: '**', redirectTo: '' },
];
