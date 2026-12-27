'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import { RefreshCw, Scale, ExternalLink, CheckCircle2 } from 'lucide-react';
import { ApiClientError, isUncertainOutcomeError, newOperationKey, splitGridApi } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import type { Dispute, DisputeDecision, DisputeStatus, Receipt } from '@/lib/types';
import { StatusBadge } from './StatusBadge';
import { ConfirmDialog } from './ConfirmDialog';

export function AdminDisputesView() {
  const { session, trackPending, resolvePending } = useAuth();
  const [statusFilter, setStatusFilter] = useState<DisputeStatus>('OPEN');
  const [disputes, setDisputes] = useState<Dispute[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [lastReceipt, setLastReceipt] = useState<Receipt | null>(null);

  const [selected, setSelected] = useState<Dispute | null>(null);
  const [decision, setDecision] = useState<DisputeDecision>('REFUND');
  const [note, setNote] = useState('');
  const [resolveKey, setResolveKey] = useState('');
  const [busy, setBusy] = useState(false);

  const [refreshTick, setRefreshTick] = useState(0);

  const loadDisputes = useCallback(() => {
    setRefreshTick((t) => t + 1);
  }, []);

  useEffect(() => {
    if (!session) return;
    let cancelled = false;
    (async () => {
      try {
        const res = await splitGridApi.listDisputes(session.accessToken, statusFilter, 20);
        if (cancelled) return;
        setDisputes(res.data.items);
        setNextCursor(res.data.nextCursor);
        setError(null);
      } catch (err) {
        if (cancelled) return;
        setError(err instanceof ApiClientError ? `${err.message} (${err.code})` : 'Failed to load disputes.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [session, statusFilter, refreshTick]);

  const openResolveModal = (d: Dispute) => {
    setSelected(d);
    setDecision('REFUND');
    setNote('');
    setResolveKey(newOperationKey());
    setError(null);
  };

  const submitResolution = async () => {
    if (!session || !selected) return;
    const trimmed = note.trim();
    if (!trimmed || trimmed.length > 500) {
      setError('Resolution note (1 to 500 characters) is required.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await splitGridApi.resolveDispute(
        session.accessToken,
        selected.id,
        resolveKey,
        decision,
        trimmed
      );
      await resolvePending(resolveKey);
      setLastReceipt(res.data);
      setSelected(null);
      await loadDisputes();
    } catch (err) {
      if (isUncertainOutcomeError(err)) {
        await trackPending({
          operationId: resolveKey,
          resourceId: selected.id,
          commandType: 'RESOLVE',
        });
        setError(`Outcome pending confirmation (${err.code}). Keep operation ID ${resolveKey} and check Recovery before retrying.`);
      } else if (err instanceof ApiClientError) {
        setError(`${err.message} (${err.code})`);
      } else {
        setError('Unable to resolve dispute.');
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Admin Dispute Review</h1>
          <p className="mt-1 text-sm text-slate-600">
            Review held milestones by triage queue and issue full RELEASE or REFUND decisions with a recorded reason. Admins cannot alter wallet balances directly.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <div className="inline-flex rounded-lg border bg-white p-1" role="tablist" aria-label="Dispute status filter">
            {(['OPEN', 'RESOLVED'] as DisputeStatus[]).map((st) => (
              <button
                key={st}
                type="button"
                role="tab"
                aria-selected={statusFilter === st}
                onClick={() => setStatusFilter(st)}
                className={`rounded-md px-3 py-1 text-xs font-semibold transition-colors ${
                  statusFilter === st ? 'bg-[#0a684e] text-white' : 'text-slate-600 hover:bg-slate-100'
                }`}
              >
                {st}
              </button>
            ))}
          </div>
          <button type="button" onClick={loadDisputes} disabled={loading} className="btn-secondary">
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            Refresh
          </button>
        </div>
      </div>

      {lastReceipt && (
        <div role="status" className="flex items-center gap-2 rounded-xl border border-[#b7e0d2] bg-[#e6f4ef] px-4 py-3 text-sm text-[#0a684e]">
          <CheckCircle2 className="h-4 w-4 shrink-0" />
          <span>
            Dispute resolved ({lastReceipt.kind}) · Tx <code className="font-mono text-xs">{lastReceipt.transactionId}</code> · Contract status: <strong>{lastReceipt.contractStatus}</strong>
          </span>
        </div>
      )}

      {error && (
        <div role="alert" className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-900">
          {error}
        </div>
      )}

      <section className="card overflow-hidden">
        {loading && disputes.length === 0 ? (
          <div className="space-y-3 p-6">
            {[1, 2].map((i) => <div key={i} className="h-16 animate-pulse rounded-lg bg-slate-100" />)}
          </div>
        ) : disputes.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <Scale className="mx-auto h-7 w-7 text-slate-400" />
            <p className="mt-2 text-sm font-medium text-slate-700">No {statusFilter.toLowerCase()} disputes.</p>
            <p className="mt-1 text-xs text-slate-500">Cases routed to DELIVERY or GENERAL queues appear here when a party disputes a submitted milestone.</p>
          </div>
        ) : (
          <div className="divide-y">
            {disputes.map((d) => (
              <div key={d.id} className="flex flex-col justify-between gap-4 p-5 lg:flex-row lg:items-center">
                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center gap-2">
                    <StatusBadge label={d.status} />
                    <StatusBadge label={d.queue} />
                    <span className="rounded bg-slate-100 px-2 py-0.5 text-xs font-medium text-slate-700">{d.reason}</span>
                    <span className="text-xs text-slate-500">Opened {d.openedAt.slice(0, 19).replace('T', ' ')}Z</span>
                  </div>
                  <p className="text-sm font-medium text-slate-900">{d.details}</p>
                  <div className="flex flex-wrap items-center gap-4 text-xs text-slate-500">
                    <span>Case: <code className="font-mono">{d.id.slice(0, 8)}…</code></span>
                    <span>Milestone: <code className="font-mono">{d.milestoneId.slice(0, 8)}…</code></span>
                    <Link href={`/contracts/${d.contractId}`} className="inline-flex items-center gap-1 font-semibold text-[#1d4ed8] hover:underline">
                      View linked contract <ExternalLink className="h-3 w-3" />
                    </Link>
                  </div>
                  {d.status === 'RESOLVED' && (
                    <div className="mt-2 rounded-lg border bg-slate-50 px-3 py-2 text-xs text-slate-700">
                      <strong>Decision: {d.decision}</strong> — {d.resolutionNote} ({d.resolvedAt?.slice(0, 19).replace('T', ' ')}Z)
                    </div>
                  )}
                </div>
                {d.status === 'OPEN' && (
                  <button type="button" onClick={() => openResolveModal(d)} className="btn-primary shrink-0">
                    Resolve case
                  </button>
                )}
              </div>
            ))}
          </div>
        )}
        {nextCursor && (
          <div className="border-t bg-slate-50 px-5 py-3 text-center">
            <button
              type="button"
              onClick={async () => {
                if (!session) return;
                const res = await splitGridApi.listDisputes(session.accessToken, statusFilter, 20, nextCursor);
                setDisputes((prev) => [...prev, ...res.data.items]);
                setNextCursor(res.data.nextCursor);
              }}
              className="btn-secondary text-xs"
            >
              Load more disputes
            </button>
          </div>
        )}
      </section>

      <ConfirmDialog
        open={selected !== null}
        title="Resolve Held Milestone Dispute"
        description="Commits atomically with the single final transfer. Cannot be reversed once resolved."
        confirmLabel={`Confirm ${decision}`}
        confirmVariant={decision === 'REFUND' ? 'primary' : 'primary'}
        busy={busy}
        onCancel={() => !busy && setSelected(null)}
        onConfirm={submitResolution}
      >
        {selected && (
          <div className="space-y-4">
            <div className="rounded-lg border bg-slate-50 p-3 text-xs text-slate-700">
              <div><strong>Queue:</strong> {selected.queue} · <strong>Reason:</strong> {selected.reason}</div>
              <div className="mt-1">{selected.details}</div>
              <div className="mt-1 font-mono text-[11px] text-slate-500">Operation Key: {resolveKey}</div>
            </div>

            <fieldset>
              <legend className="mb-2 text-xs font-semibold text-slate-700">Select final decision</legend>
              <div className="grid grid-cols-2 gap-3">
                <label className={`cursor-pointer rounded-lg border p-3 text-xs ${decision === 'REFUND' ? 'border-[#0a684e] bg-[#e6f4ef]' : 'border-slate-200'}`}>
                  <input
                    type="radio"
                    name="decision"
                    value="REFUND"
                    checked={decision === 'REFUND'}
                    onChange={() => setDecision('REFUND')}
                    className="sr-only"
                  />
                  <div className="font-bold text-slate-900">REFUND</div>
                  <div className="mt-1 text-slate-600">Destination: <strong>Client wallet</strong></div>
                </label>
                <label className={`cursor-pointer rounded-lg border p-3 text-xs ${decision === 'RELEASE' ? 'border-[#0a684e] bg-[#e6f4ef]' : 'border-slate-200'}`}>
                  <input
                    type="radio"
                    name="decision"
                    value="RELEASE"
                    checked={decision === 'RELEASE'}
                    onChange={() => setDecision('RELEASE')}
                    className="sr-only"
                  />
                  <div className="font-bold text-slate-900">RELEASE</div>
                  <div className="mt-1 text-slate-600">Destination: <strong>Worker wallet</strong></div>
                </label>
              </div>
            </fieldset>

            <div>
              <label htmlFor="resolution-note" className="mb-1.5 block text-xs font-semibold text-slate-700">
                Resolution reason (required, 1–500 chars)
              </label>
              <textarea
                id="resolution-note"
                rows={3}
                maxLength={500}
                className="input-field"
                placeholder="State evidence reviewed and why funds are directed to the chosen wallet."
                value={note}
                onChange={(e) => setNote(e.target.value)}
                required
              />
              <div className="mt-1 text-right text-[11px] text-slate-500">{note.trim().length} / 500</div>
            </div>
          </div>
        )}
      </ConfirmDialog>
    </div>
  );
}
