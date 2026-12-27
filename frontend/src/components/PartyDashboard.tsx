'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import { ArrowRight, FilePlus2, RefreshCw, Wallet as WalletIcon, LockKeyhole, FileText } from 'lucide-react';
import { splitGridApi, ApiClientError } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { formatPaiseToInr } from '@/lib/money';
import type { Contract, Wallet } from '@/lib/types';
import { StatusBadge } from './StatusBadge';

export function PartyDashboard() {
  const { session } = useAuth();
  const [wallet, setWallet] = useState<Wallet | null>(null);
  const [contracts, setContracts] = useState<Contract[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [lastChecked, setLastChecked] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [stale, setStale] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [refreshTick, setRefreshTick] = useState(0);

  const loadData = useCallback(() => {
    setRefreshTick((t) => t + 1);
  }, []);

  useEffect(() => {
    if (!session) return;
    let cancelled = false;
    (async () => {
      try {
        const [wRes, cRes] = await Promise.all([
          splitGridApi.getWallet(session.accessToken),
          splitGridApi.listContracts(session.accessToken, 20),
        ]);
        if (cancelled) return;
        setWallet(wRes.data);
        setContracts(cRes.data.items);
        setNextCursor(cRes.data.nextCursor);
        setLastChecked(new Date().toISOString());
        setStale(false);
        setError(null);
      } catch (err) {
        if (cancelled) return;
        setStale(true);
        setError(err instanceof ApiClientError ? `${err.message} (${err.code})` : 'Failed to refresh dashboard.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [session, refreshTick]);

  const loadMore = async () => {
    if (!session || !nextCursor) return;
    try {
      const res = await splitGridApi.listContracts(session.accessToken, 20, nextCursor);
      setContracts((prev) => [...prev, ...res.data.items]);
      setNextCursor(res.data.nextCursor);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Unable to load more contracts.');
    }
  };

  if (!session) return null;

  const activeEscrowMinor = contracts
    .filter((c) => c.status === 'ACTIVE')
    .reduce((acc, c) => acc + c.escrowMinor, 0);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">
            {session.role === 'CLIENT' ? 'Client Dashboard' : 'Supplier Dashboard'}
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            {session.role === 'CLIENT'
              ? 'Create agreements, reserve full escrow before work starts, and approve verified deliveries.'
              : 'Accept immutable terms, verify funded escrow, submit batches, and issue short-lived delivery proofs.'}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button type="button" onClick={loadData} disabled={loading} className="btn-secondary">
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
            Refresh
          </button>
          {session.role === 'CLIENT' && (
            <Link href="/contracts/new" className="btn-primary">
              <FilePlus2 className="h-4 w-4" />
              New contract
            </Link>
          )}
        </div>
      </div>

      {error && (
        <div role="alert" className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
          <span className="font-semibold">{stale ? 'Showing last known values (stale): ' : ''}</span>
          {error}
        </div>
      )}

      {/* KPI cards */}
      <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
        <div className="card p-5">
          <div className="flex items-center justify-between text-xs font-medium text-slate-500">
            <span>{session.role === 'CLIENT' ? 'Spendable Wallet' : 'Earned Wallet'}</span>
            <WalletIcon className="h-4 w-4 text-[#0a684e]" />
          </div>
          <div className="mt-2 text-2xl font-bold tracking-tight text-slate-900 tabular">
            {loading && !wallet ? (
              <span className="inline-block h-7 w-32 animate-pulse rounded bg-slate-200" />
            ) : wallet ? (
              formatPaiseToInr(wallet.balanceMinor)
            ) : (
              'Unavailable'
            )}
          </div>
          <div className="mt-1 text-xs text-slate-500">
            Simulated INR · {stale ? 'Stale read' : lastChecked ? `Checked ${lastChecked.slice(11, 19)}Z` : 'Authoritative read'}
          </div>
        </div>

        <div className="card p-5">
          <div className="flex items-center justify-between text-xs font-medium text-slate-500">
            <span>Reserved in Active Escrow</span>
            <LockKeyhole className="h-4 w-4 text-[#1d4ed8]" />
          </div>
          <div className="mt-2 text-2xl font-bold tracking-tight text-slate-900 tabular">
            {loading && contracts.length === 0 ? (
              <span className="inline-block h-7 w-32 animate-pulse rounded bg-slate-200" />
            ) : (
              formatPaiseToInr(activeEscrowMinor)
            )}
          </div>
          <div className="mt-1 text-xs text-slate-500">
            Across {contracts.filter((c) => c.status === 'ACTIVE').length} active contract(s) shown
          </div>
        </div>

        <div className="card p-5">
          <div className="flex items-center justify-between text-xs font-medium text-slate-500">
            <span>Contracts</span>
            <FileText className="h-4 w-4 text-slate-500" />
          </div>
          <div className="mt-2 text-2xl font-bold tracking-tight text-slate-900 tabular">
            {contracts.length}
          </div>
          <div className="mt-1 text-xs text-slate-500">
            {contracts.filter((c) => c.milestones.some((m) => m.status === 'DISPUTED')).length} with open disputes
          </div>
        </div>
      </div>

      {/* Contract list */}
      <section className="card overflow-hidden" aria-labelledby="contracts-heading">
        <div className="flex items-center justify-between border-b px-5 py-4">
          <h2 id="contracts-heading" className="text-base font-semibold text-slate-900">
            Shared Contracts
          </h2>
          {stale && <StatusBadge label="STALE" tone="amber" />}
        </div>

        {loading && contracts.length === 0 ? (
          <div className="space-y-3 p-5">
            {[1, 2, 3].map((i) => (
              <div key={i} className="h-14 animate-pulse rounded-lg bg-slate-100" />
            ))}
          </div>
        ) : contracts.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <p className="text-sm font-medium text-slate-700">No contracts yet.</p>
            <p className="mt-1 text-xs text-slate-500">
              {session.role === 'CLIENT'
                ? 'Create your first milestone agreement (such as Market delivery) to reserve simulated funds.'
                : 'Wait for a client to create and assign an agreement to your worker ID.'}
            </p>
            {session.role === 'CLIENT' && (
              <Link href="/contracts/new" className="btn-primary mt-4">
                <FilePlus2 className="h-4 w-4" />
                Create Market delivery
              </Link>
            )}
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-5 py-3">Contract</th>
                  <th className="px-5 py-3">Status</th>
                  <th className="px-5 py-3">Milestones</th>
                  <th className="px-5 py-3 text-right">Total</th>
                  <th className="px-5 py-3 text-right">Escrow</th>
                  <th className="px-5 py-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {contracts.map((c) => {
                  const settled = c.milestones.filter((m) => m.status === 'RELEASED' || m.status === 'REFUNDED').length;
                  return (
                    <tr key={c.id} className="hover:bg-slate-50/80">
                      <td className="px-5 py-3.5">
                        <div className="font-semibold text-slate-900">{c.title}</div>
                        <div className="font-mono text-[11px] text-slate-500">{c.id}</div>
                      </td>
                      <td className="px-5 py-3.5">
                        <StatusBadge label={c.status} />
                      </td>
                      <td className="px-5 py-3.5 text-slate-600 tabular">
                        {settled} / {c.milestones.length} settled
                      </td>
                      <td className="px-5 py-3.5 text-right font-semibold text-slate-900 tabular">
                        {formatPaiseToInr(c.totalMinor)}
                      </td>
                      <td className="px-5 py-3.5 text-right font-medium text-[#1d4ed8] tabular">
                        {formatPaiseToInr(c.escrowMinor)}
                      </td>
                      <td className="px-5 py-3.5 text-right">
                        <Link
                          href={`/contracts/${c.id}`}
                          className="inline-flex items-center gap-1 text-sm font-semibold text-[#0a684e] hover:underline"
                        >
                          Open
                          <ArrowRight className="h-3.5 w-3.5" />
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}

        {nextCursor && (
          <div className="border-t bg-slate-50 px-5 py-3 text-center">
            <button type="button" onClick={loadMore} className="btn-secondary text-xs">
              Load more contracts
            </button>
          </div>
        )}
      </section>
    </div>
  );
}
