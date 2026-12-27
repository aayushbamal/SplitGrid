import { describe, expect, it } from 'vitest';
import { ApiClientError, isUncertainOutcomeError } from './apiClient';

describe('API error classification', () => {
  it('flags UNKNOWN_OUTCOME, RETRY_LATER, and RATE_LIMITED as uncertain/retryable', () => {
    for (const code of ['UNKNOWN_OUTCOME', 'RETRY_LATER', 'RATE_LIMITED']) {
      const err = new ApiClientError(503, {
        code,
        message: 'msg',
        requestId: 'req-1',
        operationId: 'op-1',
        retryable: true,
      });
      expect(isUncertainOutcomeError(err)).toBe(true);
    }
  });

  it('does not flag terminal business conflicts as uncertain outcomes', () => {
    for (const code of ['KEY_REUSED', 'STATE_CONFLICT', 'PROOF_INVALID', 'INSUFFICIENT_FUNDS', 'FORBIDDEN']) {
      const err = new ApiClientError(409, {
        code,
        message: 'msg',
        requestId: 'req-1',
        retryable: false,
      });
      expect(isUncertainOutcomeError(err)).toBe(false);
    }
  });
});
