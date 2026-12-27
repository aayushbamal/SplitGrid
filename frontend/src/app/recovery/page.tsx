'use client';

import React, { useCallback, useState } from 'react';
import Link from 'next/link';
import { RotateCcw, Search, CheckCircle2, AlertTriangle, Trash2 } from 'lucide-react';
import { ApiClientError, splitGridApi } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { formatPaiseToInr } from '@/lib/money';
import { RECOVERY_POLL_SCHEDULE_MS, UUID_V4_REGEX, type OperationLookup } from '@/lib/types';
import { SplitGridWordmark } from '@/components/SplitGridLogo';

export default function RecoveryPage() {
  const { session, online, pendingRefs, resolvePending, getReplayIntent } = useAuth();
  const [lookupId, setLookupId] = useState('');
  const [lookupResult, setLookupResult] = useState<OperationLookup | null>(null);
  const [lookupMessage, setLookupMessage] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const checkOperation = useCallback(
    async (opId: string) => {
      if (!session) return;
      const clean = opId.trim().toLowerCase();
      if (!UUID_V4_REGEX.test(clean)) {
        setLookupMessage('Operation ID must be a canonical UUID v4.');
        setLookupResult(null);
        return;
      }
      setBusyId(clean);
      setLookupMessage(null);
      try {
        const res = await splitGridApi.lookupOperation(session.accessToken, clean);
        setLookupResult(res.data);
        await resolvePending(clean);
      } catch (err) {
        setLookupResult(null);
        if (err instanceof ApiClientError && err.code === 'OPERATION_NOT_VISIBLE') {
          setLookupMessage(
            'No committed record is visible for this operation key yet. Missing lookup alone does NOT prove failure — check again or replay only the identical in-memory request.'
          );
        } else if (err instanceof ApiClientError) {
          setLookupMessage(`${err.code}: ${err.message}`);
        } else {
          setLookupMessage('Lookup unavailable right now.');
        }
      } finally {
        setBusyId(null);
      }
    },
    [session, resolvePending]
  );

  const pollWithBackoff = async (opId: string) => {
    if (!session || !online) return;
    setBusyId(`poll-${opId}`);
    setLookupMessage(`Polling ${opId} with capped backoff (max 30s)…`);
    for (let i = 0; i < RECOVERY_POLL_SCHEDULE_MS.length; i++) {
      if (!navigator.onLine) {
        setLookupMessage('Paused because browser went offline.');
        break;
      }
      try {
        const res = await splitGridApi.lookupOperation(session.accessToken, opId);
        setLookupResult(res.data);
        setLookupMessage(null);
        await resolvePending(opId);
        setBusyId(null);
        return;
      } catch (err) {
        if (err instanceof ApiClientError && err.code !== 'OPERATION_NOT_VISIBLE') {
          setLookupMessage(`${err.code}: ${err.message}`);
          break;
        }
      }
      await new Promise((r) => setTimeout(r, RECOVERY_POLL_SCHEDULE_MS[i]));
    }
    setLookupMessage((prev) => prev ?? 'Polling window ended (30s) with no visible commit. Use manual check or verify contract state before creating a new intent.');
    setBusyId(null);
  };

  if (!session) {
    return (
      <div className="card p-8 text-center">
        <SplitGridWordmark tone="dark" size="md" className="mb-4" />
        <p className="text-sm text-slate-700">Sign in to inspect your pending operation references and look up committed receipts.</p>
        <Link href="/" className="btn-primary mt-4">Go to sign in</Link>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Operation Recovery & Receipt Lookup</h1>
        <p className="mt-1 text-sm text-slate-600">
          Authoritative strong-read lookup scoped strictly to your actor ID. IndexedDB holds only non-secret operation references (never raw proof tokens).
        </p>
      </div>

      {/* Manual lookup */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          void checkOperation(lookupId);
        }}
        className="card p-5 space-y-3"
      >
        <label htmlFor="lookup-op-id" className="block text-xs font-semibold text-slate-700">
          Look up committed receipt by Idempotency-Key (UUID v4)
        </label>
        <div className="flex flex-wrap gap-3">
          <div className="relative min-w-[260px] flex-1">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
            <input
              id="lookup-op-id"
              placeholder="e.g. 44444444-4444-4444-8444-444444444444"
              className="input-field pl-9 font-mono text-xs"
              value={lookupId}
              onChange={(e) => setLookupId(e.target.value)}
            />
          </div>
          <button type="submit" disabled={busyId !== null} className="btn-primary">
            Check status
          </button>
        </div>

        {lookupResult && (
          <div role="status" className="rounded-xl border border-[#b7e0d2] bg-[#e6f4ef] p-4 text-xs text-[#0a684e] space-y-1.5">
            <div className="flex items-center gap-2 text-sm font-semibold">
              <CheckCircle2 className="h-4 w-4" />
              COMMITTED (original HTTP {lookupResult.originalStatus})
            </div>
            <div className="font-mono text-slate-800 space-y-0.5">
              <div>operationId: {lookupResult.operationId}</div>
              <div>contractId: {lookupResult.receipt.contractId} ({lookupResult.receipt.contractStatus})</div>
              {lookupResult.receipt.milestoneId && (
                <div>milestoneId: {lookupResult.receipt.milestoneId} ({lookupResult.receipt.milestoneStatus})</div>
              )}
              {lookupResult.receipt.transactionId && (
                <div>
                  transactionId: {lookupResult.receipt.transactionId} · {lookupResult.receipt.kind}{' '}
                  {formatPaiseToInr(lookupResult.receipt.amountMinor ?? 0)}
                </div>
              )}
              <div>recordedAt: {lookupResult.receipt.recordedAt}</div>
            </div>
            <Link href={`/contracts/${lookupResult.receipt.contractId}`} className="inline-block font-semibold underline">
              Open contract to refresh authoritative state
            </Link>
          </div>
        )}

        {lookupMessage && (
          <div role="status" className="flex items-start gap-2 rounded-lg border border-amber-300 bg-amber-50 px-3 py-2.5 text-xs text-amber-950">
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-700" />
            <span>{lookupMessage}</span>
          </div>
        )}
      </form>

      {/* Pending operation references */}
      <section className="card overflow-hidden">
        <div className="border-b px-5 py-4">
          <h2 className="text-base font-semibold text-slate-900">
            Pending Operation References ({pendingRefs.length})
          </h2>
        </div>
        {pendingRefs.length === 0 ? (
          <div className="px-6 py-10 text-center text-xs text-slate-500">
            No unresolved operation references for this account.
          </div>
        ) : (
          <div className="divide-y">
            {pendingRefs.map((ref) => {
              const replayIntent = getReplayIntent(ref.operationId);
              return (
                <div key={ref.operationId} className="flex flex-col justify-between gap-3 p-5 sm:flex-row sm:items-center">
                  <div className="space-y-1 text-xs">
                    <div className="flex items-center gap-2">
                      <span className="rounded bg-amber-100 px-2 py-0.5 font-semibold text-amber-900">{ref.commandType}</span>
                      <span className="text-slate-500">{ref.createdAt.slice(0, 19).replace('T', ' ')}Z</span>
                    </div>
                    <div className="font-mono text-slate-800">{ref.operationId}</div>
                    <div className="text-slate-500">
                      {replayIntent
                        ? 'Identical in-memory payload still available for one safe replay.'
                        : 'Page reloaded or token cleared — lookup & contract refresh only (never reconstructs proof tokens).'}
                    </div>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      onClick={() => {
                        setLookupId(ref.operationId);
                        void checkOperation(ref.operationId);
                      }}
                      disabled={busyId !== null}
                      className="btn-secondary text-xs"
                    >
                      Check now
                    </button>
                    <button
                      type="button"
                      onClick={() => void pollWithBackoff(ref.operationId)}
                      disabled={busyId !== null || !online}
                      className="btn-secondary text-xs"
                    >
                      <RotateCcw className="h-3.5 w-3.5" />
                      Auto-poll (30s)
                    </button>
                    {replayIntent && (
                      <button
                        type="button"
                        onClick={async () => {
                          setBusyId(`replay-${ref.operationId}`);
                          setLookupMessage(null);
                          try {
                            await replayIntent.replay();
                            await checkOperation(ref.operationId);
                          } catch (err) {
                            setLookupMessage(err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Replay still uncertain.');
                          } finally {
                            setBusyId(null);
                          }
                        }}
                        disabled={busyId !== null || !online}
                        className="btn-primary text-xs"
                      >
                        Replay identical key
                      </button>
                    )}
                    <button
                      type="button"
                      aria-label={`Dismiss pending reference ${ref.operationId}`}
                      onClick={() => void resolvePending(ref.operationId)}
                      className="btn-secondary !px-2.5 text-xs text-slate-500"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}
