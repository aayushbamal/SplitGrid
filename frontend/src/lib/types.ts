export type Role = 'CLIENT' | 'WORKER' | 'ADMIN';
export type ContractStatus = 'CREATED' | 'ACCEPTED' | 'ACTIVE' | 'CLOSED';
export type MilestoneStatus =
  | 'PENDING'
  | 'SUBMITTED'
  | 'IN_TRANSIT'
  | 'DELIVERED_PENDING_INSPECTION'
  | 'DISPUTED'
  | 'RELEASED'
  | 'REFUNDED';
export type VerificationMode = 'IN_PERSON_QR' | 'SHIPPED_PARCEL';
export type ShipmentDeliveryStatus = 'IN_TRANSIT' | 'DELIVERED' | 'LOST' | 'RTO';
export type CourierEventStatus = 'DELIVERED' | 'LOST' | 'RTO';
export type ReleaseSource = 'CLIENT_CONFIRM' | 'AUTO_RELEASE';
export type DisputeReason = 'MISSING_ITEMS' | 'QUALITY' | 'OTHER';
export type DisputeQueue = 'DELIVERY' | 'GENERAL';
export type DisputeStatus = 'OPEN' | 'RESOLVED';
export type DisputeDecision = 'RELEASE' | 'REFUND';
export type TransferKind = 'FUND' | 'RELEASE' | 'REFUND';

export interface Session {
  accessToken: string;
  expiresAt: string;
  userId: string;
  role: Role;
}

export interface Wallet {
  accountId: string;
  balanceMinor: number;
  currency: 'INR';
}

export interface Page<T> {
  items: T[];
  nextCursor: string | null;
}

export interface Shipment {
  courierName: string;
  trackingNumber: string;
  dispatchNote?: string;
  deliveryStatus: ShipmentDeliveryStatus;
  dispatchedAt: string;
  deliveredAt?: string;
  inspectionExpiresAt?: string;
  inspectionWindowSeconds: number;
  confirmedAt?: string;
  releaseSource?: ReleaseSource;
}

export interface Milestone {
  id: string;
  position: number;
  criteria: string;
  amountMinor: number;
  dueAt: string;
  status: MilestoneStatus;
  verificationMode?: VerificationMode;
  inspectionWindowSeconds?: number;
  disputeId?: string;
  shipment?: Shipment;
}

export interface Contract {
  id: string;
  clientId: string;
  workerId: string;
  title: string;
  status: ContractStatus;
  totalMinor: number;
  escrowMinor: number;
  createdAt: string;
  milestones: Milestone[];
}

export interface Proof {
  milestoneId: string;
  token: string;
  expiresAt: string;
}

export interface Receipt {
  operationId: string;
  contractId: string;
  contractStatus: ContractStatus;
  milestoneId?: string;
  milestoneStatus?: MilestoneStatus;
  disputeId?: string;
  transactionId?: string;
  kind?: TransferKind;
  amountMinor?: number;
  recordedAt: string;
}

export interface OperationLookup {
  operationId: string;
  state: 'COMMITTED';
  originalStatus: 200 | 201;
  receipt: Receipt;
}

export interface Transfer {
  transactionId: string;
  contractId: string;
  milestoneId?: string;
  kind: TransferKind;
  amountMinor: number;
  createdAt: string;
}

export interface Dispute {
  id: string;
  contractId: string;
  milestoneId: string;
  reason: DisputeReason;
  details: string;
  queue: DisputeQueue;
  status: DisputeStatus;
  openedAt: string;
  decision?: DisputeDecision;
  resolutionNote?: string;
  resolvedAt?: string;
}

export interface EndpointStatus {
  name: string;
  reachable: boolean;
}

export interface Metrics {
  observedAt: string;
  endpoints: EndpointStatus[];
  retries: number;
  replays: number;
  unknownOutcomes: number;
}

export interface ReconciliationReport {
  checkedAt: string;
  violationCount: number;
  counts: {
    Q1: number;
    Q2: number;
    Q3: number;
    Q4: number;
    Q5: number;
    Q6: number;
  };
}

export interface ApiErrorBody {
  code: string;
  message: string;
  requestId: string;
  operationId?: string;
  retryable: boolean;
}

export const DEMO_ACCOUNTS = [
  { email: 'client@example.test', role: 'CLIENT' as Role, label: 'Client (Restaurant)', id: '00000000-0000-4000-8000-000000000001' },
  { email: 'worker@example.test', role: 'WORKER' as Role, label: 'Worker (Supplier)', id: '00000000-0000-4000-8000-000000000002' },
  { email: 'admin@example.test', role: 'ADMIN' as Role, label: 'Admin (Reviewer)', id: '00000000-0000-4000-8000-000000000003' },
  { email: 'other@example.test', role: 'CLIENT' as Role, label: 'Other Client (Isolation)', id: '00000000-0000-4000-8000-000000000004' },
];

export const PROOF_TOKEN_REGEX = /^[A-Za-z0-9_-]{43}$/;
export const UUID_V4_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const RECOVERY_POLL_SCHEDULE_MS = [1000, 2000, 4000, 5000, 5000, 5000, 5000, 3000];
