/**
 * Strict integer paise arithmetic & INR formatting (1 INR = 100 paise).
 * Never uses floating-point arithmetic for monetary conversion or summation.
 */

export const MIN_AMOUNT_MINOR = 1;
export const MAX_AMOUNT_MINOR = 100_000_000; // ₹10,00,000.00

const INR_INPUT_REGEX = /^(\d+)(?:\.(\d{1,2}))?$/;

/**
 * Parses a human-entered INR decimal string (e.g. "3000", "3000.5", "3000.50") into integer paise.
 * Rejects floats with >2 decimals, negative signs, exponents, commas, whitespace-only, or out-of-range values.
 */
export function parseInrToPaise(raw: string): { ok: true; paise: number } | { ok: false; error: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { ok: false, error: 'Amount is required.' };
  }
  const match = INR_INPUT_REGEX.exec(trimmed);
  if (!match) {
    return { ok: false, error: 'Enter a valid INR amount with at most 2 decimal places (no symbols or exponents).' };
  }
  const rupeesPart = Number.parseInt(match[1], 10);
  const paiseStr = (match[2] ?? '').padEnd(2, '0');
  const paisePart = Number.parseInt(paiseStr, 10);

  if (!Number.isSafeInteger(rupeesPart) || !Number.isSafeInteger(paisePart)) {
    return { ok: false, error: 'Amount exceeds safe integer range.' };
  }
  const total = rupeesPart * 100 + paisePart;
  if (!Number.isSafeInteger(total) || total < MIN_AMOUNT_MINOR || total > MAX_AMOUNT_MINOR) {
    return { ok: false, error: 'Amount must be between ₹0.01 and ₹10,00,000.00.' };
  }
  return { ok: true, paise: total };
}

/**
 * Formats integer paise using Indian numbering system (e.g. 2000000 -> "₹20,000.00").
 */
export function formatPaiseToInr(paise: number, showZeroDecimals = true): string {
  if (!Number.isSafeInteger(paise)) {
    return '—';
  }
  const negative = paise < 0;
  const abs = Math.abs(paise);
  const rupees = Math.floor(abs / 100);
  const frac = abs % 100;
  const formattedRupees = formatIndianGrouping(rupees);
  const sign = negative ? '-' : '';
  if (!showZeroDecimals && frac === 0) {
    return `${sign}₹${formattedRupees}`;
  }
  return `${sign}₹${formattedRupees}.${String(frac).padStart(2, '0')}`;
}

function formatIndianGrouping(n: number): string {
  const s = String(n);
  if (s.length <= 3) return s;
  const lastThree = s.slice(-3);
  const rest = s.slice(0, -3).replace(/\B(?=(\d{2})+(?!\d))/g, ',');
  return `${rest},${lastThree}`;
}

export function sumPaise(values: number[]): { ok: true; total: number } | { ok: false; error: string } {
  let total = 0;
  for (const v of values) {
    if (!Number.isSafeInteger(v) || v < MIN_AMOUNT_MINOR || v > MAX_AMOUNT_MINOR) {
      return { ok: false, error: 'All milestone amounts must be positive integer paise values.' };
    }
    total += v;
    if (!Number.isSafeInteger(total) || total > MAX_AMOUNT_MINOR) {
      return { ok: false, error: 'Total exceeds ₹10,00,000.00 maximum.' };
    }
  }
  return { ok: true, total };
}
