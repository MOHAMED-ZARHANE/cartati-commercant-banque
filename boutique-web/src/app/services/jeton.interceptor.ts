import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

import { Session } from './session';

/** Ajoute le jeton aux demandes du commerçant, et à elles seules : la boutique n'en a pas besoin. */
export const jetonInterceptor: HttpInterceptorFn = (demande, suite) => {
  if (!demande.url.startsWith('/api/merchants/')) {
    return suite(demande);
  }
  const session = inject(Session);
  const router = inject(Router);
  const jeton = session.jeton();
  const envoyee = jeton
    ? demande.clone({ setHeaders: { Authorization: `Bearer ${jeton}` } })
    : demande;

  return suite(envoyee).pipe(
    catchError((erreur: HttpErrorResponse) => {
      // 401 : le jeton a expiré, il faut se reconnecter
      if (erreur.status === 401) {
        session.fermer();
        void router.navigateByUrl('/connexion');
      }
      return throwError(() => erreur);
    }),
  );
};
