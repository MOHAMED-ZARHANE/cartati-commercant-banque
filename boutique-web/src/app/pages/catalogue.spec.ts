import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { CataloguePage } from './catalogue';

const PRODUITS = [
  { id: 'p1', name: 'Coussin', description: 'En laine', price: 19990 },
  { id: 'p2', name: 'Verres', description: 'Lot de 6', price: 12990 },
];

describe('Catalogue', () => {
  let page: ComponentFixture<CataloguePage>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    page = TestBed.createComponent(CataloguePage);
    http = TestBed.inject(HttpTestingController);
    page.detectChanges();
  });

  afterEach(() => http.verify());

  function bouton(texte: string): HTMLButtonElement {
    const boutons: HTMLButtonElement[] = Array.from(page.nativeElement.querySelectorAll('button'));
    return boutons.find((b) => (b.ariaLabel ?? b.textContent ?? '').includes(texte))!;
  }

  function cliquer(texte: string): void {
    bouton(texte).click();
    page.detectChanges();
  }

  it('affiche les prix en dirhams', () => {
    http.expectOne('/api/shop/products').flush(PRODUITS);
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('199,90 DH');
  });

  it('envoie les quantités sans les prix, puis ouvre le paiement', () => {
    const naviguer = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    http.expectOne('/api/shop/products').flush(PRODUITS);
    page.detectChanges();
    expect(page.nativeElement.textContent).toContain('Votre panier est vide.');
    expect(bouton('Commander')).toBeUndefined();

    cliquer('Ajouter Coussin');
    cliquer('Ajouter Coussin');
    cliquer('Ajouter Verres');
    cliquer('Retirer Verres');
    expect(page.nativeElement.querySelector('.panier').textContent).toContain('399,80 DH');
    cliquer('Commander');
    expect(bouton('Commander').disabled).toBe(true);

    const demande = http.expectOne('/api/shop/orders');
    expect(demande.request.body).toEqual({ lines: [{ productId: 'p1', quantity: 2 }] });
    demande.flush({ id: 'c1', total: 39980, lines: [] });
    expect(naviguer).toHaveBeenCalledWith(['/commande', 'c1']);
  });

  it('affiche un message si le service est arrêté', () => {
    http.expectOne('/api/shop/products').error(new ProgressEvent('error'));
    page.detectChanges();

    expect(page.nativeElement.textContent).toContain('La boutique ne répond pas');
  });
});
