import { enCentimes, enDirhams } from './dirhams';

describe('Montants', () => {
  it('donne des centimes exacts', () => {
    // 19.99 * 100, 1.15 * 100 et 0.29 * 100 sont faux en JavaScript
    expect(enCentimes('19,99')).toBe(1999);
    expect(enCentimes('1.15')).toBe(115);
    expect(enCentimes('0,29')).toBe(29);
    expect(enCentimes('50')).toBe(5000);
    expect(enCentimes(' 50,5 ')).toBe(5050);
    expect(enCentimes('0,01')).toBe(1);
  });

  it('refuse ce qui n’est pas un montant', () => {
    for (const faux of ['', 'abc', '-1', '1,234', '1e3', '1 000', ',50', '12345678']) {
      expect(enCentimes(faux), faux).toBeNull();
    }
  });

  it('remplit un champ avec le même montant', () => {
    for (const centimes of [1, 29, 115, 1999, 5000, 14990]) {
      expect(enCentimes(enDirhams(centimes))).toBe(centimes);
    }
    expect(enDirhams(14990)).toBe('149,90');
  });
});
