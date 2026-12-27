'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import { RefreshCw, Search, History } from 'lucide-react';
import { ApiClientError, splitGridApi } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { formatPaiseToInr } from '@/lib/money';
import type { Transfer } from '@/lib/types';
import { SplitGridWordmark } from '@/components/SplitGridLogo';
import { StatusBadge } from '@/components/StatusBadge';

export default function TransactionsPage() {
  const { session } = useAuth();
  const [contractFilter, setContractFilter] = useState('');
  const [appliedFilter, setAppliedFilter] = useState('');
  const [items, setItems] = useState<Transfer[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [refreshTick, setRefreshTick] = useState(0);

  const load = useCallback(() => {
    setRefreshTick((t) => t + 1);
  }, []);

  useEffect(() => {
    if (!session) return;
    let cancelled = false;
    (async () => {
      try {
        const res = await splitGridApi.listTransactions(
          session.accessToken,
          appliedFilter.trim() || null,
          20
        );
        if (cancelled) return;
        setItems(res.data.items);
        setNextCursor(res.data.nextCursor);
        setError(null);
      } catch (err) {
        if (cancelled) return;
        setError(err instanceof ApiClientError ? `${err.message} (${err.code})` : 'Failed to load ledger history.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [session, appliedFilter, refreshTick]);

  if (!session) {
    return (
      <div className="card p-8 text-center">
        <SplitGridWordmark tone="dark" size="md" className="mb-4" />
        <p className="text-sm text-slate-700">Sign in to inspect ledger history.</p>
        <Link href="/" className="btn-primary mt-4">Go to sign in</Link>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Ledger Transfer History</h1>
          <p className="mt-1 text-sm text-slate-600">
            Immutable double-entry transfers (one receipt per FUND, RELEASE, or REFUND). Private wallet balances are never exposed to counterparties.
          </p>
        </div>
        <button type="button" onClick={load} disabled={loading} className="btn-secondary">
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          Refresh
        </button>
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          setAppliedFilter(contractFilter);
        }}
        className="card flex flex-wrap items-center gap-3 p-4"
      >
        <div className="relative min-w-[240px] flex-1">
          <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            aria-label="Filter by Contract UUID"
            placeholder="Filter by Contract UUID (optional)"
            className="input-field pl-9 font-mono text-xs"
            value={contractFilter}
            onChange={(e) => setContractFilter(e.target.value)}
          />
        </div>
        <button type="submit" className="btn-primary">Apply filter</button>
        {appliedFilter && (
          <button
            type="button"
            onClick={() => {
              setContractFilter('');
              setAppliedFilter('');
            }}
            className="btn-secondary"
          >
            Clear
          </button>
        )}
      </form>

      {error && (
        <div role="alert" className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-900">
          {error}
        </div>
      )}

      <section className="card overflow-hidden">
        {loading && items.length === 0 ? (
          <div className="space-y-3 p-5">
            {[1, 2, 3].map((i) => <div key={i} className="h-12 animate-pulse rounded-lg bg-slate-100" />)}
          </div>
        ) : items.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <History className="mx-auto h-7 w-7 text-slate-400" />
            <p className="mt-2 text-sm font-medium text-slate-700">No posted transfers found.</p>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-5 py-3">Kind</th>
                  <th className="px-5 py-3">Contract</th>
                  <th className="px-5 py-3">Transaction ID</th>
                  <th className="px-5 py-3">Recorded (UTC)</th>
                  <th className="px-5 py-3 text-right">Amount</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {items.map((t) => (
                  <tr key={t.transactionId} className="hover:bg-slate-50/70">
                    <td className="px-5 py-3"><StatusBadge label={t.kind} /></td>
                    <td className="px-5 py-3">
                      <Link href={`/contracts/${t.contractId}`} className="font-mono text-xs text-[#1d4ed8] hover:underline">
                        {t.contractId.slice(0, 8)}…
                      </Link>
                    </td>
                    <td className="px-5 py-3 font-mono text-xs text-slate-700">{t.transactionId}</td>
                    <td className="px-5 py-3 text-xs text-slate-500 tabular">{t.createdAt.slice(0, 19).replace('T', ' ')}Z</td>
                    <td className="px-5 py-3 text-right font-semibold text-slate-900 tabular">{formatPaiseToInr(t.amountMinor)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {nextCursor && (
          <div className="border-t bg-slate-50 px-5 py-3 text-center">
            <button
              type="button"
              onClick={async () => {
                const res = await splitGridApi.listTransactions(
                  session.accessToken,
                  appliedFilter.trim() || null,
                  20,
                  nextCursor
                );
                setItems((prev) => [...prev, ...res.data.items]);
                setNextCursor(res.data.nextCursor);
              }}
              className="btn-secondary text-xs"
            >
              Load more transfers
            </button>
          </div>
        )}
      </section>
    </div>
  );
}
