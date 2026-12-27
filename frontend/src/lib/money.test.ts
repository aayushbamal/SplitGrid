import { describe, expect, it } from 'vitest';
import { formatPaiseToInr, parseInrToPaise, sumPaise } from './money';

describe('money helpers (strict integer paise)', () => {
  it('parses valid INR amounts to exact integer paise', () => {
    expect(parseInrToPaise('3000')).toEqual({ ok: true, paise: 300_000 });
    expect(parseInrToPaise('4000.5')).toEqual({ ok: true, paise: 400_050 });
    expect(parseInrToPaise('0.01')).toEqual({ ok: true, paise: 1 });
    expect(parseInrToPaise('1000000')).toEqual({ ok: true, paise: 100_000_000 });
  });

  it('rejects excess decimals, exponents, negatives, zero, and symbols', () => {
    for (const bad of ['', '0', '-10', '10.123', '1e5', '₹100', '1,000', '1000000.01', 'abc']) {
      expect(parseInrToPaise(bad).ok).toBe(false);
    }
  });

  it('formats paise with Indian digit grouping', () => {
    expect(formatPaiseToInr(2_000_000)).toBe('₹20,000.00');
    expect(formatPaiseToInr(1_000_000)).toBe('₹10,000.00');
    expect(formatPaiseToInr(100_000_000)).toBe('₹10,00,000.00');
    expect(formatPaiseToInr(300_000, false)).toBe('₹3,000');
  });

  it('sums Market delivery milestones accurately', () => {
    expect(sumPaise([300_000, 400_000, 300_000])).toEqual({ ok: true, total: 1_000_000 });
  });
});
