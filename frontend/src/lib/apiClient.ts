import type {
  ApiErrorBody,
  Contract,
  CourierEventStatus,
  Dispute,
  DisputeDecision,
  DisputeReason,
  DisputeStatus,
  Metrics,
  OperationLookup,
  Page,
  Proof,
  Receipt,
  ReconciliationReport,
  Session,
  Transfer,
  VerificationMode,
  Wallet,
} from './types';

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;
  readonly requestId: string;
  readonly operationId?: string;
  readonly retryable: boolean;
  readonly retryAfterSeconds?: number;

  constructor(status: number, body: ApiErrorBody, retryAfterSeconds?: number) {
    super(body.message);
    this.name = 'ApiClientError';
    this.status = status;
    this.code = body.code;
    this.requestId = body.requestId;
    this.operationId = body.operationId;
    this.retryable = body.retryable;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export interface CommandCallResult<T> {
  status: number;
  data: T;
  replayed: boolean;
  requestId: string;
}

const CLIENT_TIMEOUT_MS = 18_000; // Strictly higher than proxy 15s and backend 8s budgets

export function newOperationKey(): string {
  return crypto.randomUUID();
}

export interface CreateContractPayload {
  workerId: string;
  title: string;
  totalMinor: number;
  milestones: Array<{
    amountMinor: number;
    criteria: string;
    dueAt: string;
    verificationMode?: VerificationMode;
    inspectionWindowSeconds?: number;
  }>;
}

export interface ShipMilestonePayload {
  courierName: string;
  trackingNumber: string;
  dispatchNote?: string;
}

async function request<T>(
  method: 'GET' | 'POST',
  path: string,
  options: {
    token?: string;
    body?: unknown;
    idempotencyKey?: string;
    fetchImpl?: typeof fetch;
  } = {}
): Promise<CommandCallResult<T>> {
  const fetchFn = options.fetchImpl ?? fetch;
  const headers: Record<string, string> = {
    Accept: 'application/json',
  };
  if (options.token) {
    headers.Authorization = `Bearer ${options.token}`;
  }
  if (method === 'POST') {
    headers['Content-Type'] = 'application/json';
  }
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey;
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), CLIENT_TIMEOUT_MS);

  try {
    const res = await fetchFn(`/api/v1${path}`, {
      method,
      headers,
      body: method === 'POST' ? JSON.stringify(options.body ?? {}) : undefined,
      cache: 'no-store',
      signal: controller.signal,
    });

    const reqId = res.headers.get('x-request-id') ?? '';
    const replayed = res.headers.get('idempotency-replayed') === 'true';
    const retryAfterHeader = res.headers.get('retry-after');
    const retryAfter = retryAfterHeader ? Number.parseInt(retryAfterHeader, 10) : undefined;

    let parsed: unknown = null;
    try {
      parsed = await res.json();
    } catch {
      parsed = null;
    }

    if (!res.ok) {
      const errBody: ApiErrorBody =
        parsed && typeof parsed === 'object' && 'code' in parsed
          ? (parsed as ApiErrorBody)
          : {
              code: res.status === 503 ? 'UNKNOWN_OUTCOME' : 'INTERNAL_ERROR',
              message: `Request failed with HTTP ${res.status}.`,
              requestId: reqId || 'unknown',
              operationId: options.idempotencyKey,
              retryable: res.status === 429 || res.status === 503,
            };
      throw new ApiClientError(res.status, errBody, Number.isFinite(retryAfter) ? retryAfter : undefined);
    }

    return { status: res.status, data: parsed as T, replayed, requestId: reqId };
  } catch (err) {
    if (err instanceof ApiClientError) {
      throw err;
    }
    throw new ApiClientError(503, {
      code: method === 'POST' ? 'UNKNOWN_OUTCOME' : 'RETRY_LATER',
      message:
        method === 'POST'
          ? 'Network response lost. Check pending operation status before retrying.'
          : 'Network unavailable.',
      requestId: 'client-network-error',
      operationId: options.idempotencyKey,
      retryable: true,
    });
  } finally {
    clearTimeout(timer);
  }
}

export const splitGridApi = {
  login: (email: string, password: string) =>
    request<Session>('POST', '/auth/login', { body: { email: email.trim().toLowerCase(), password } }),

  getWallet: (token: string) => request<Wallet>('GET', '/accounts/me', { token }),

  listContracts: (token: string, limit = 20, cursor?: string | null) => {
    const qs = new URLSearchParams({ limit: String(limit) });
    if (cursor) qs.set('cursor', cursor);
    return request<Page<Contract>>('GET', `/contracts?${qs.toString()}`, { token });
  },

  getContract: (token: string, contractId: string) =>
    request<Contract>('GET', `/contracts/${contractId}`, { token }),

  createContract: (token: string, key: string, payload: CreateContractPayload) =>
    request<Receipt>('POST', '/contracts', { token, idempotencyKey: key, body: payload }),

  acceptContract: (token: string, contractId: string, key: string) =>
    request<Receipt>('POST', `/contracts/${contractId}/accept`, { token, idempotencyKey: key, body: {} }),

  fundContract: (token: string, contractId: string, key: string) =>
    request<Receipt>('POST', `/contracts/${contractId}/fund`, { token, idempotencyKey: key, body: {} }),

  submitMilestone: (token: string, milestoneId: string, key: string) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/submit`, { token, idempotencyKey: key, body: {} }),

  issueProofQr: (token: string, milestoneId: string) =>
    request<Proof>('POST', `/milestones/${milestoneId}/proof/qr`, { token, body: {} }),

  verifyMilestone: (token: string, milestoneId: string, key: string, proofToken: string) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/verify`, {
      token,
      idempotencyKey: key,
      body: { token: proofToken, confirmed: true },
    }),

  shipMilestone: (token: string, milestoneId: string, key: string, payload: ShipMilestonePayload) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/ship`, {
      token,
      idempotencyKey: key,
      body: payload,
    }),

  confirmDelivery: (token: string, milestoneId: string, key: string) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/confirm-delivery`, {
      token,
      idempotencyKey: key,
      body: { confirmed: true },
    }),

  recordCourierEvent: (
    token: string,
    milestoneId: string,
    key: string,
    eventId: string,
    status: CourierEventStatus
  ) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/courier-event`, {
      token,
      idempotencyKey: key,
      body: { eventId: eventId.trim(), status },
    }),

  openDispute: (token: string, milestoneId: string, key: string, reason: DisputeReason, details: string) =>
    request<Receipt>('POST', `/milestones/${milestoneId}/dispute`, {
      token,
      idempotencyKey: key,
      body: { reason, details: details.trim() },
    }),

  listDisputes: (token: string, status: DisputeStatus = 'OPEN', limit = 20, cursor?: string | null) => {
    const qs = new URLSearchParams({ status, limit: String(limit) });
    if (cursor) qs.set('cursor', cursor);
    return request<Page<Dispute>>('GET', `/disputes?${qs.toString()}`, { token });
  },

  resolveDispute: (
    token: string,
    disputeId: string,
    key: string,
    decision: DisputeDecision,
    resolutionNote: string
  ) =>
    request<Receipt>('POST', `/disputes/${disputeId}/resolve`, {
      token,
      idempotencyKey: key,
      body: { decision, resolutionNote: resolutionNote.trim() },
    }),

  listTransactions: (token: string, contractId?: string | null, limit = 20, cursor?: string | null) => {
    const qs = new URLSearchParams({ limit: String(limit) });
    if (contractId) qs.set('contractId', contractId);
    if (cursor) qs.set('cursor', cursor);
    return request<Page<Transfer>>('GET', `/transactions?${qs.toString()}`, { token });
  },

  lookupOperation: (token: string, operationId: string) =>
    request<OperationLookup>('GET', `/operations/${operationId}`, { token }),

  getAdminMetrics: (token: string) => request<Metrics>('GET', '/admin/metrics', { token }),

  getAdminReconciliation: (token: string) =>
    request<ReconciliationReport>('GET', '/admin/reconciliation', { token }),
};

export function isUncertainOutcomeError(err: unknown): err is ApiClientError {
  return (
    err instanceof ApiClientError &&
    (err.code === 'UNKNOWN_OUTCOME' || err.code === 'RETRY_LATER' || err.code === 'RATE_LIMITED')
  );
}
