'use client';

import React, { useCallback, useEffect, useState } from 'react';
import Link from 'next/link';
import {
  Activity,
  CheckCircle2,
  AlertTriangle,
  RefreshCw,
  Server,
  Terminal,
  Copy,
  Check,
  ShieldAlert,
  Truck,
} from 'lucide-react';
import {
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
} from 'recharts';
import { ApiClientError, newOperationKey, splitGridApi } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { UUID_REGEX, type CourierEventStatus, type Metrics, type ReconciliationReport } from '@/lib/types';
import { StatusBadge } from '@/components/StatusBadge';
import { SplitGridWordmark } from '@/components/SplitGridLogo';

const OPERATOR_COMMANDS = [
  {
    id: 'verify',
    title: '1. Verify 3-node YugabyteDB membership & RF 3 placement',
    cmd: 'EXPECTED_CONTEXT=<local-context> bash chaos/verify-cluster.sh',
  },
  {
    id: 't10',
    title: '2. T10 — Arm single-node kill at M2 pre-commit barrier (restores on exit)',
    cmd: 'touch chaos/runs/arm_m2 && EXPECTED_CONTEXT=<local-context> RUN_DIR=chaos/runs/t10-$(date +%s) bash chaos/interrupt-m2.sh',
  },
  {
    id: 't11',
    title: '3. T11 — Bounded quorum-loss test (stops 2 of 3 nodes, restores same volumes)',
    cmd: 'EXPECTED_CONTEXT=<local-context> RUN_DIR=chaos/runs/t11-$(date +%s) bash chaos/t11-quorum-loss.sh yb2 yb3',
  },
  {
    id: 'restore',
    title: '4. Emergency recovery — start all 3 nodes without deleting volumes',
    cmd: 'EXPECTED_CONTEXT=<local-context> bash chaos/restore-cluster.sh',
  },
];

export default function ReliabilityPage() {
  const { session } = useAuth();
  const [metrics, setMetrics] = useState<Metrics | null>(null);
  const [metricsError, setMetricsError] = useState<string | null>(null);
  const [report, setReport] = useState<ReconciliationReport | null>(null);
  const [reportError, setReportError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [courierMilestoneId, setCourierMilestoneId] = useState('');
  const [courierEventId, setCourierEventId] = useState('');
  const [courierStatus, setCourierStatus] = useState<CourierEventStatus>('DELIVERED');
  const [courierBusy, setCourierBusy] = useState(false);
  const [courierMsg, setCourierMsg] = useState<string | null>(null);
  const [courierErr, setCourierErr] = useState<string | null>(null);

  const [refreshTick, setRefreshTick] = useState(0);

  const loadAll = useCallback(() => {
    setLoading(true);
    setRefreshTick((t) => t + 1);
  }, []);

  useEffect(() => {
    if (!session || session.role !== 'ADMIN') return;
    let cancelled = false;
    (async () => {
      try {
        const mRes = await splitGridApi.getAdminMetrics(session.accessToken);
        if (!cancelled) {
          setMetrics(mRes.data);
          setMetricsError(null);
        }
      } catch (err) {
        if (!cancelled) {
          setMetricsError(err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Metrics unavailable.');
        }
      }

      try {
        const rRes = await splitGridApi.getAdminReconciliation(session.accessToken);
        if (!cancelled) {
          setReport(rRes.data);
          setReportError(null);
        }
      } catch (err) {
        if (!cancelled) {
          setReportError(err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Reconciliation unavailable.');
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [session, refreshTick]);

  if (!session) {
    return (
      <div className="card p-8 text-center">
        <SplitGridWordmark tone="dark" size="md" className="mb-4" />
        <p className="text-sm text-slate-700">Sign in as ADMIN to view live reliability and reconciliation metrics.</p>
        <Link href="/" className="btn-primary mt-4">Go to sign in</Link>
      </div>
    );
  }

  if (session.role !== 'ADMIN') {
    return (
      <div className="card p-8 text-center">
        <p className="text-sm font-medium text-slate-800">Admin role required for reliability and reconciliation reports.</p>
        <Link href="/" className="btn-secondary mt-4">Back to dashboard</Link>
      </div>
    );
  }

  const chartData = report
    ? [
        { check: 'Q1', findings: report.counts.Q1 },
        { check: 'Q2', findings: report.counts.Q2 },
        { check: 'Q3', findings: report.counts.Q3 },
        { check: 'Q4', findings: report.counts.Q4 },
        { check: 'Q5', findings: report.counts.Q5 },
        { check: 'Q6', findings: report.counts.Q6 },
      ]
    : [];

  const copyCmd = async (id: string, cmd: string) => {
    try {
      await navigator.clipboard.writeText(cmd);
      setCopiedId(id);
      setTimeout(() => setCopiedId(null), 1800);
    } catch {
      // Clipboard may be blocked
    }
  };

  const submitCourierEvent = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session) return;
    setCourierMsg(null);
    setCourierErr(null);
    const msId = courierMilestoneId.trim().toLowerCase();
    const evtId = courierEventId.trim() || `lab-${Date.now()}`;
    if (!UUID_REGEX.test(msId)) {
      setCourierErr('Milestone ID must be a canonical UUID.');
      return;
    }
    if (evtId.length < 3 || evtId.length > 100) {
      setCourierErr('Event ID must be 3 to 100 characters.');
      return;
    }
    setCourierBusy(true);
    try {
      const key = newOperationKey();
      const res = await splitGridApi.recordCourierEvent(session.accessToken, msId, key, evtId, courierStatus);
      setCourierMsg(
        `Recorded ${courierStatus} (event=${evtId}) → milestone status ${res.data.milestoneStatus}. op=${res.data.operationId}`
      );
      setCourierEventId('');
      loadAll();
    } catch (err) {
      setCourierErr(err instanceof ApiClientError ? `${err.code}: ${err.message}` : 'Failed to post courier event.');
    } finally {
      setCourierBusy(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">System Reliability & Chaos Lab</h1>
          <p className="mt-1 text-sm text-slate-600">
            Live API metrics, direct YSQL endpoint reachability, independent Q1–Q6 reconciliation checks, and guarded WSL2 operator procedures.
          </p>
        </div>
        <button type="button" onClick={loadAll} disabled={loading} className="btn-primary">
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          {loading ? 'Checking…' : 'Run live check & Q1–Q6'}
        </button>
      </div>

      {/* Metrics counters — never display unavailable as 0 */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div className="card p-5">
          <div className="text-xs font-medium text-slate-500">Transaction Retries</div>
          <div className="mt-2 text-2xl font-bold tabular text-slate-900">
            {metrics && !metricsError ? metrics.retries : 'Unavailable'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            {metricsError ? 'Stale / unreachable' : metrics ? `Observed ${metrics.observedAt.slice(11, 19)}Z` : 'Awaiting read'}
          </div>
        </div>
        <div className="card p-5">
          <div className="text-xs font-medium text-slate-500">Idempotency Replays</div>
          <div className="mt-2 text-2xl font-bold tabular text-[#0a684e]">
            {metrics && !metricsError ? metrics.replays : 'Unavailable'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">Same-key duplicate protection hits</div>
        </div>
        <div className="card p-5">
          <div className="text-xs font-medium text-slate-500">Unknown Outcomes</div>
          <div className="mt-2 text-2xl font-bold tabular text-amber-800">
            {metrics && !metricsError ? metrics.unknownOutcomes : 'Unavailable'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">In-memory counter (resets on API restart)</div>
        </div>
        <div className="card p-5">
          <div className="text-xs font-medium text-slate-500">Q1–Q6 Findings</div>
          <div className={`mt-2 text-2xl font-bold tabular ${report && !reportError && report.violationCount === 0 ? 'text-[#0a684e]' : 'text-red-700'}`}>
            {report && !reportError ? report.violationCount : 'Unavailable'}
          </div>
          <div className="mt-1 text-[11px] text-slate-500">
            {reportError ? 'Report unavailable' : report ? `Checked ${report.checkedAt.slice(11, 19)}Z` : 'Awaiting scan'}
          </div>
        </div>
      </div>

      {(metricsError || reportError) && (
        <div role="alert" className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-xs text-amber-950 space-y-1">
          {metricsError && <div><strong>Metrics unavailable:</strong> {metricsError}</div>}
          {reportError && <div><strong>Reconciliation unavailable:</strong> {reportError}</div>}
        </div>
      )}

      {/* Direct Endpoint Reachability */}
      <section className="card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Server className="h-4 w-4 text-slate-700" />
            <h2 className="text-base font-semibold text-slate-900">YSQL Endpoint Reachability</h2>
          </div>
          <span className="text-xs text-slate-500">Direct TCP probes bypassing driver load balancing (not Raft leadership proof)</span>
        </div>
        {metrics ? (
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            {metrics.endpoints.map((ep) => (
              <div key={ep.name} className="flex items-center justify-between rounded-lg border bg-slate-50 px-4 py-3">
                <span className="font-mono text-sm font-semibold text-slate-800">{ep.name}</span>
                <StatusBadge label={ep.reachable ? 'REACHABLE' : 'UNREACHABLE'} tone={ep.reachable ? 'emerald' : 'red'} />
              </div>
            ))}
          </div>
        ) : (
          <p className="text-xs text-slate-500">Endpoint probe results unavailable.</p>
        )}
      </section>

      {/* Reconciliation Q1-Q6 Table & Chart */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <section className="card p-5 lg:col-span-6 space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
              <Activity className="h-4 w-4 text-[#0a684e]" /> Independent Reconciliation (Q1–Q6)
            </h2>
            {report && !reportError && (
              <StatusBadge
                label={report.violationCount === 0 ? 'CLEAN (0)' : `${report.violationCount} FINDINGS`}
                tone={report.violationCount === 0 ? 'emerald' : 'red'}
              />
            )}
          </div>
          {report ? (
            <table className="w-full text-left text-sm">
              <thead className="border-b bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                <tr>
                  <th className="px-3 py-2">Check</th>
                  <th className="px-3 py-2">Rule</th>
                  <th className="px-3 py-2 text-right">Findings</th>
                </tr>
              </thead>
              <tbody className="divide-y text-xs">
                {[
                  ['Q1', 'Two balanced opposite entries per transfer', report.counts.Q1],
                  ['Q2', 'Balances equal opening + signed postings, non-negative', report.counts.Q2],
                  ['Q3', 'Escrow reserve, funding & closure match milestones', report.counts.Q3],
                  ['Q4', 'Terminal states, QR/shipment proofs, inspection & dispute holds', report.counts.Q4],
                  ['Q5', 'Posting source/destination wallets match identities', report.counts.Q5],
                  ['Q6', 'Committed idempotency keys linked to ledger receipts', report.counts.Q6],
                ].map(([code, desc, count]) => (
                  <tr key={String(code)}>
                    <td className="px-3 py-2.5 font-mono font-bold text-slate-800">{code}</td>
                    <td className="px-3 py-2.5 text-slate-600">{desc}</td>
                    <td className="px-3 py-2.5 text-right font-mono font-bold tabular">
                      {Number(count) === 0 ? (
                        <span className="inline-flex items-center gap-1 text-[#0a684e]">
                          <CheckCircle2 className="h-3.5 w-3.5" /> 0
                        </span>
                      ) : (
                        <span className="inline-flex items-center gap-1 text-red-700">
                          <AlertTriangle className="h-3.5 w-3.5" /> {count}
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            <p className="text-xs text-slate-500">Reconciliation report currently unavailable (never rendered as zero).</p>
          )}
        </section>

        <section className="card p-5 lg:col-span-6 space-y-4">
          <h2 className="text-base font-semibold text-slate-900">Findings Distribution</h2>
          {report ? (
            <div className="h-64 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={chartData}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="check" tick={{ fontSize: 12 }} />
                  <YAxis allowDecimals={false} tick={{ fontSize: 12 }} />
                  <Tooltip />
                  <Bar dataKey="findings" fill={report.violationCount === 0 ? '#0a684e' : '#b42318'} radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          ) : (
            <div className="flex h-64 items-center justify-center rounded-lg border border-dashed text-xs text-slate-500">
              Run reconciliation to plot live findings.
            </div>
          )}
        </section>
      </div>

      {/* Simulated Courier Tracking Feed (SHIPPED_PARCEL Admin Lab) */}
      <section className="card p-5 space-y-4">
        <div>
          <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
            <Truck className="h-4 w-4 text-[#1d4ed8]" /> Simulated Courier Tracking Feed (Admin Lab)
          </h2>
          <p className="mt-1 text-xs text-slate-600">
            Posts courier events for <code>SHIPPED_PARCEL</code> milestones through the same state machine as the HMAC-signed <code>POST /api/v1/webhooks/courier</code> endpoint. Marking <strong>DELIVERED</strong> starts the inspection timer; <strong>LOST</strong> / <strong>RTO</strong> blocks auto-release for safe dispute/refund.
          </p>
        </div>
        <form onSubmit={submitCourierEvent} className="grid grid-cols-1 gap-3 md:grid-cols-12 md:items-end">
          <div className="md:col-span-5">
            <label htmlFor="courier-ms-id" className="mb-1 block text-xs font-semibold text-slate-700">
              Milestone UUID
            </label>
            <input
              id="courier-ms-id"
              className="input-field font-mono text-xs"
              placeholder="Paste IN_TRANSIT milestone UUID"
              value={courierMilestoneId}
              onChange={(e) => setCourierMilestoneId(e.target.value)}
              required
            />
          </div>
          <div className="md:col-span-3">
            <label htmlFor="courier-evt-id" className="mb-1 block text-xs font-semibold text-slate-700">
              Event ID (optional)
            </label>
            <input
              id="courier-evt-id"
              className="input-field font-mono text-xs"
              placeholder="Auto-generated if blank"
              value={courierEventId}
              onChange={(e) => setCourierEventId(e.target.value)}
            />
          </div>
          <div className="md:col-span-2">
            <label htmlFor="courier-status" className="mb-1 block text-xs font-semibold text-slate-700">
              Courier Status
            </label>
            <select
              id="courier-status"
              className="input-field"
              value={courierStatus}
              onChange={(e) => setCourierStatus(e.target.value as CourierEventStatus)}
            >
              <option value="DELIVERED">DELIVERED</option>
              <option value="LOST">LOST</option>
              <option value="RTO">RTO</option>
            </select>
          </div>
          <div className="md:col-span-2">
            <button type="submit" disabled={courierBusy} className="btn-primary w-full text-xs">
              {courierBusy ? 'Posting…' : 'Post event'}
            </button>
          </div>
        </form>
        {courierMsg && (
          <div role="status" className="rounded-lg border border-[#b7e0d2] bg-[#e6f4ef] px-3 py-2 text-xs font-medium text-[#0a684e] break-all">
            {courierMsg}
          </div>
        )}
        {courierErr && (
          <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-xs font-medium text-red-800 break-all">
            {courierErr}
          </div>
        )}
      </section>

      {/* Guarded Chaos Lab Operator Guide */}
      <section className="card p-5 space-y-4">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 className="text-base font-semibold text-slate-900 flex items-center gap-2">
              <Terminal className="h-4 w-4 text-slate-700" /> Chaos Demonstration Commands (WSL2 Operator Only)
            </h2>
            <p className="mt-1 text-xs text-slate-600">
              Per <strong>SECURITY.md</strong>, this web UI has zero permission to stop containers and mounts no Docker socket. Execute these guarded commands from your isolated WSL2 terminal.
            </p>
          </div>
          <span className="inline-flex items-center gap-1 rounded-full bg-slate-100 px-2.5 py-1 text-[11px] font-semibold text-slate-700 shrink-0">
            <ShieldAlert className="h-3.5 w-3.5" /> Read-only web console
          </span>
        </div>

        <div className="space-y-3">
          {OPERATOR_COMMANDS.map((item) => (
            <div key={item.id} className="rounded-lg border bg-slate-950 p-3 text-slate-100">
              <div className="mb-1.5 flex items-center justify-between gap-2">
                <span className="text-xs font-medium text-slate-300">{item.title}</span>
                <button
                  type="button"
                  onClick={() => copyCmd(item.id, item.cmd)}
                  className="inline-flex items-center gap-1 rounded bg-slate-800 px-2 py-1 text-[11px] font-medium text-slate-200 hover:bg-slate-700"
                >
                  {copiedId === item.id ? <Check className="h-3 w-3 text-emerald-400" /> : <Copy className="h-3 w-3" />}
                  {copiedId === item.id ? 'Copied' : 'Copy'}
                </button>
              </div>
              <code className="block overflow-x-auto font-mono text-xs text-emerald-300">{item.cmd}</code>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
