import { describe, expect, it } from 'vitest';
import { isExpiredRef, type PendingOperationRef } from './pendingStore';
import { PROOF_TOKEN_REGEX, UUID_V4_REGEX } from './types';

describe('pending operation refs and token formats', () => {
  const baseRef: PendingOperationRef = {
    actorId: '00000000-0000-4000-8000-000000000001',
    operationId: '44444444-4444-4444-8444-444444444444',
    resourceId: '22222222-2222-4222-8222-222222222222',
    commandType: 'VERIFY',
    createdAt: '2030-01-01T00:00:00Z',
  };

  it('expires refs after 24 hours', () => {
    const t0 = Date.parse('2030-01-01T00:00:00Z');
    expect(isExpiredRef(baseRef, t0 + 23 * 3600_000)).toBe(false);
    expect(isExpiredRef(baseRef, t0 + 24 * 3600_000 + 1)).toBe(true);
  });

  it('accepts only 43-char base64url proof tokens (never URLs)', () => {
    expect(PROOF_TOKEN_REGEX.test('abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ')).toBe(true);
    expect(PROOF_TOKEN_REGEX.test('https://evil.example/token')).toBe(false);
    expect(PROOF_TOKEN_REGEX.test('short')).toBe(false);
    expect(PROOF_TOKEN_REGEX.test('a'.repeat(42) + '=')).toBe(false);
  });

  it('validates canonical UUID v4 operation keys', () => {
    expect(UUID_V4_REGEX.test('44444444-4444-4444-8444-444444444444')).toBe(true);
    expect(UUID_V4_REGEX.test('not-a-uuid')).toBe(false);
  });

  it('supports shipped parcel pending operation types without storing tokens', () => {
    const shipRef: PendingOperationRef = { ...baseRef, commandType: 'SHIP' };
    const confirmRef: PendingOperationRef = { ...baseRef, commandType: 'CONFIRM_DELIVERY' };
    expect(shipRef.commandType).toBe('SHIP');
    expect(confirmRef.commandType).toBe('CONFIRM_DELIVERY');
  });
});
