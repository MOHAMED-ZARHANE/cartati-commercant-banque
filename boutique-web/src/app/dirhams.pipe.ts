import { Pipe, PipeTransform } from '@angular/core';

const FORMAT = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2 });

/** Affiche des centimes en dirhams : 19990 devient 199,90 DH. */
@Pipe({ name: 'dirhams' })
export class DirhamsPipe implements PipeTransform {
  transform(centimes: number): string {
    return `${FORMAT.format(centimes / 100)} DH`;
  }
}
