import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';

import { routes } from './app.routes';
import { jetonInterceptor } from './services/jeton.interceptor';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideHttpClient(withInterceptors([jetonInterceptor])),
    // withComponentInputBinding donne aux pages les valeurs de l'adresse (orderId, transactionId)
    provideRouter(routes, withComponentInputBinding()),
  ],
};
