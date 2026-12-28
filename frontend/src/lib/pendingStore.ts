/**
 * P1 IndexedDB store for non-secret pending operation references (per SECURITY.md):
 * - Stores ONLY actorId, operationId, resourceId, commandType, timestamp.
 * - NEVER stores raw proof tokens, passwords, or JWT bearer tokens.
 * - Partitioned by actorId.
 * - Expires abandoned references after 24 hours.
 * - Purges completed references immediately and clears on explicit sign-out.
 */

export interface PendingOperationRef {
  actorId: string;
  operationId: string;
  resourceId: string;
  commandType:
    | 'CREATE_CONTRACT'
    | 'ACCEPT'
    | 'FUND'
    | 'SUBMIT'
    | 'VERIFY'
    | 'SHIP'
    | 'CONFIRM_DELIVERY'
    | 'COURIER_EVENT'
    | 'DISPUTE'
    | 'RESOLVE';
  createdAt: string;
}

const DB_NAME = 'splitgrid-pending-refs';
const STORE_NAME = 'operations';
const DB_VERSION = 1;
const EXPIRY_MS = 24 * 60 * 60 * 1000;

function hasIndexedDb(): boolean {
  return typeof indexedDB !== 'undefined';
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        const store = db.createObjectStore(STORE_NAME, { keyPath: ['actorId', 'operationId'] });
        store.createIndex('byActor', 'actorId', { unique: false });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Failed to open IndexedDB'));
  });
}

export function isExpiredRef(ref: PendingOperationRef, nowMs = Date.now()): boolean {
  const created = Date.parse(ref.createdAt);
  return Number.isNaN(created) || nowMs - created > EXPIRY_MS;
}

export async function savePendingRef(ref: PendingOperationRef): Promise<void> {
  if (!hasIndexedDb()) return;
  const db = await openDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).put({
        actorId: ref.actorId,
        operationId: ref.operationId,
        resourceId: ref.resourceId,
        commandType: ref.commandType,
        createdAt: ref.createdAt,
      });
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } finally {
    db.close();
  }
}

export async function listPendingRefsForActor(actorId: string): Promise<PendingOperationRef[]> {
  if (!hasIndexedDb()) return [];
  const db = await openDb();
  try {
    const rows = await new Promise<PendingOperationRef[]>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const idx = tx.objectStore(STORE_NAME).index('byActor');
      const req = idx.getAll(IDBKeyRange.only(actorId));
      req.onsuccess = () => resolve((req.result as PendingOperationRef[]) ?? []);
      req.onerror = () => reject(req.error);
    });
    const now = Date.now();
    const expired = rows.filter((r) => isExpiredRef(r, now));
    for (const r of expired) {
      await removePendingRef(actorId, r.operationId);
    }
    return rows
      .filter((r) => !isExpiredRef(r, now))
      .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
  } finally {
    db.close();
  }
}

export async function removePendingRef(actorId: string, operationId: string): Promise<void> {
  if (!hasIndexedDb()) return;
  const db = await openDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).delete([actorId, operationId]);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  } finally {
    db.close();
  }
}

export async function clearPendingRefsForActor(actorId: string): Promise<void> {
  if (!hasIndexedDb()) return;
  const refs = await listPendingRefsForActor(actorId);
  for (const r of refs) {
    await removePendingRef(actorId, r.operationId);
  }
}
