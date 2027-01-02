/**
 * Lit un montant tapé en dirhams et le donne en centimes : 50,5 devient 5050.
 * On assemble les chiffres, sans calcul à virgule : 19.99 * 100 donne 1998.9999999999998 en JavaScript.
 */
export function enCentimes(texte: string): number | null {
  const morceaux = /^\s*(\d{1,7})(?:[.,](\d{1,2}))?\s*$/.exec(texte);
  if (!morceaux) {
    return null;
  }
  const [, dirhams, centimes = ''] = morceaux;
  return Number(dirhams + centimes.padEnd(2, '0'));
}

/** L'inverse, pour remplir un champ : 14990 devient 149,90. */
export function enDirhams(centimes: number): string {
  const chiffres = String(centimes).padStart(3, '0');
  return `${chiffres.slice(0, -2)},${chiffres.slice(-2)}`;
}
