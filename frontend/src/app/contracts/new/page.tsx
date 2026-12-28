'use client';

import React, { useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import Link from 'next/link';
import { ArrowLeft, Plus, Trash2, Sparkles, Package } from 'lucide-react';
import { ApiClientError, isUncertainOutcomeError, newOperationKey, splitGridApi } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { formatPaiseToInr, parseInrToPaise, sumPaise } from '@/lib/money';
import { UUID_REGEX, type VerificationMode } from '@/lib/types';
import { SplitGridWordmark } from '@/components/SplitGridLogo';

interface DraftMilestone {
  amountInr: string;
  criteria: string;
  dueLocal: string;
  verificationMode: VerificationMode;
  inspectionWindowSeconds: number;
}

function futureLocalIso(daysAhead: number): string {
  const dt = new Date(Date.now() + daysAhead * 86_400_000);
  dt.setSeconds(0, 0);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())}T${pad(dt.getHours())}:${pad(dt.getMinutes())}`;
}

export default function NewContractPage() {
  const { session, trackPending, resolvePending } = useAuth();
  const router = useRouter();

  const [workerId, setWorkerId] = useState('00000000-0000-4000-8000-000000000002');
  const [title, setTitle] = useState('');
  const [totalInr, setTotalInr] = useState('');
  const [milestones, setMilestones] = useState<DraftMilestone[]>([
    {
      amountInr: '',
      criteria: '',
      dueLocal: futureLocalIso(2),
      verificationMode: 'IN_PERSON_QR',
      inspectionWindowSeconds: 172800,
    },
  ]);
  const [operationKey, setOperationKey] = useState<string>(() => newOperationKey());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const parsed = useMemo(() => {
    const milestoneResults = milestones.map((m) => parseInrToPaise(m.amountInr));
    const allValid = milestoneResults.every((r) => r.ok);
    const derived = allValid
      ? sumPaise(milestoneResults.map((r) => (r.ok ? r.paise : 0)))
      : { ok: false as const, error: 'Fix invalid milestone amounts.' };
    const totalRes = parseInrToPaise(totalInr);
    return { milestoneResults, derived, totalRes };
  }, [milestones, totalInr]);

  if (!session) {
    return (
      <div className="card p-8 text-center">
        <SplitGridWordmark tone="dark" size="md" className="mb-4" />
        <p className="text-sm text-slate-700">Please sign in as a client to create a contract.</p>
        <Link href="/" className="btn-primary mt-4">Go to sign in</Link>
      </div>
    );
  }

  if (session.role !== 'CLIENT') {
    return (
      <div className="card p-8 text-center">
        <p className="text-sm font-medium text-slate-800">Only CLIENT accounts can create escrow contracts.</p>
        <Link href="/" className="btn-secondary mt-4">Back to dashboard</Link>
      </div>
    );
  }

  const fillMarketDelivery = () => {
    setWorkerId('00000000-0000-4000-8000-000000000002');
    setTitle('Market delivery');
    setTotalInr('10000');
    setMilestones([
      { amountInr: '3000', criteria: 'Receive 30 sealed crates', dueLocal: futureLocalIso(2), verificationMode: 'IN_PERSON_QR', inspectionWindowSeconds: 172800 },
      { amountInr: '4000', criteria: 'Receive 40 sealed crates', dueLocal: futureLocalIso(3), verificationMode: 'IN_PERSON_QR', inspectionWindowSeconds: 172800 },
      { amountInr: '3000', criteria: 'Receive 30 sealed crates', dueLocal: futureLocalIso(4), verificationMode: 'IN_PERSON_QR', inspectionWindowSeconds: 172800 },
    ]);
    setOperationKey(newOperationKey());
    setError(null);
  };

  const fillRemotePortrait = () => {
    setWorkerId('00000000-0000-4000-8000-000000000002');
    setTitle('Remote portrait parcel');
    setTotalInr('10000');
    setMilestones([
      {
        amountInr: '5000',
        criteria: 'Portrait sketch packed and delivered via tracked parcel',
        dueLocal: futureLocalIso(4),
        verificationMode: 'SHIPPED_PARCEL',
        inspectionWindowSeconds: 172800,
      },
      {
        amountInr: '5000',
        criteria: 'Framed final portrait delivered via courier & inspected',
        dueLocal: futureLocalIso(7),
        verificationMode: 'SHIPPED_PARCEL',
        inspectionWindowSeconds: 259200,
      },
    ]);
    setOperationKey(newOperationKey());
    setError(null);
  };

  const addMilestone = () => {
    if (milestones.length >= 10) return;
    setMilestones((prev) => [
      ...prev,
      {
        amountInr: '',
        criteria: '',
        dueLocal: futureLocalIso(prev.length + 2),
        verificationMode: 'IN_PERSON_QR',
        inspectionWindowSeconds: 172800,
      },
    ]);
  };

  const updateMilestone = (idx: number, patch: Partial<DraftMilestone>) => {
    setMilestones((prev) => prev.map((m, i) => (i === idx ? { ...m, ...patch } : m)));
  };

  const removeMilestone = (idx: number) => {
    if (milestones.length <= 1) return;
    setMilestones((prev) => prev.filter((_, i) => i !== idx));
  };

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (!UUID_REGEX.test(workerId.trim())) {
      setError('Worker ID must be a canonical UUID.');
      return;
    }
    const cleanTitle = title.trim();
    if (!cleanTitle || cleanTitle.length > 100) {
      setError('Contract title must be 1 to 100 characters.');
      return;
    }
    if (!parsed.totalRes.ok) {
      setError(`Contract total: ${parsed.totalRes.error}`);
      return;
    }
    const preparedMilestones = [];
    for (let i = 0; i < milestones.length; i++) {
      const m = milestones[i];
      const amt = parsed.milestoneResults[i];
      if (!amt.ok) {
        setError(`Milestone M${i + 1}: ${amt.error}`);
        return;
      }
      const crit = m.criteria.trim();
      if (!crit || crit.length > 500) {
        setError(`Milestone M${i + 1}: Criteria must be 1 to 500 characters.`);
        return;
      }
      const dueMs = Date.parse(m.dueLocal);
      if (Number.isNaN(dueMs) || dueMs <= Date.now()) {
        setError(`Milestone M${i + 1}: Due date must be in the future.`);
        return;
      }
      preparedMilestones.push({
        amountMinor: amt.paise,
        criteria: crit,
        dueAt: new Date(dueMs).toISOString(),
        verificationMode: m.verificationMode,
        ...(m.verificationMode === 'SHIPPED_PARCEL'
          ? { inspectionWindowSeconds: m.inspectionWindowSeconds }
          : {}),
      });
    }
    if (!parsed.derived.ok || parsed.derived.total !== parsed.totalRes.paise) {
      setError('Milestone sum must equal the contract total exactly (integer paise).');
      return;
    }

    setBusy(true);
    try {
      const res = await splitGridApi.createContract(session.accessToken, operationKey, {
        workerId: workerId.trim().toLowerCase(),
        title: cleanTitle,
        totalMinor: parsed.totalRes.paise,
        milestones: preparedMilestones,
      });
      await resolvePending(operationKey);
      router.push(`/contracts/${res.data.contractId}`);
    } catch (err) {
      if (isUncertainOutcomeError(err)) {
        await trackPending({
          operationId: operationKey,
          resourceId: 'new-contract',
          commandType: 'CREATE_CONTRACT',
        });
        setError(
          `Creation outcome uncertain (${err.code}). Key ${operationKey} preserved — check Recovery before creating another contract.`
        );
      } else if (err instanceof ApiClientError) {
        setError(`${err.message} (${err.code})`);
      } else {
        setError('Unable to create contract.');
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link href="/" className="inline-flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-slate-900">
            <ArrowLeft className="h-3.5 w-3.5" /> Back to dashboard
          </Link>
          <h1 className="mt-2 text-2xl font-bold tracking-tight text-slate-900">Create Milestone Contract</h1>
          <p className="mt-1 text-sm text-slate-600">
            Terms become immutable once accepted by the assigned worker. All amounts are converted strictly to integer paise.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="button" onClick={fillMarketDelivery} className="btn-secondary">
            <Sparkles className="h-4 w-4 text-[#0a684e]" />
            Load Market delivery preset
          </button>
          <button type="button" onClick={fillRemotePortrait} className="btn-secondary">
            <Package className="h-4 w-4 text-[#1d4ed8]" />
            Load Remote portrait preset
          </button>
        </div>
      </div>

      <form onSubmit={onSubmit} className="card space-y-6 p-6">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="worker-id" className="mb-1.5 block text-xs font-semibold text-slate-700">
              Assigned Worker UUID
            </label>
            <input
              id="worker-id"
              className="input-field font-mono text-xs"
              value={workerId}
              onChange={(e) => setWorkerId(e.target.value)}
              required
            />
            <button
              type="button"
              onClick={() => setWorkerId('00000000-0000-4000-8000-000000000002')}
              className="mt-1 text-[11px] font-medium text-[#0a684e] hover:underline"
            >
              Use demo supplier (worker@example.test)
            </button>
          </div>
          <div>
            <label htmlFor="contract-title" className="mb-1.5 block text-xs font-semibold text-slate-700">
              Contract Title (1–100 chars)
            </label>
            <input
              id="contract-title"
              maxLength={100}
              placeholder="e.g. Market delivery"
              className="input-field"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              required
            />
          </div>
        </div>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="contract-total" className="mb-1.5 block text-xs font-semibold text-slate-700">
              Agreed Total (Simulated INR)
            </label>
            <input
              id="contract-total"
              inputMode="decimal"
              placeholder="10000"
              className="input-field tabular"
              value={totalInr}
              onChange={(e) => setTotalInr(e.target.value)}
              required
            />
            <p className="mt-1 text-[11px] text-slate-500">
              At most 2 decimal places · Integer paise:{' '}
              <span className="font-mono">{parsed.totalRes.ok ? parsed.totalRes.paise : '—'}</span>
            </p>
          </div>
          <div className="rounded-lg border bg-slate-50 p-3 text-xs">
            <div className="font-semibold text-slate-700">Derived Milestone Sum</div>
            <div className="mt-1 text-lg font-bold tabular text-slate-900">
              {parsed.derived.ok ? formatPaiseToInr(parsed.derived.total) : '—'}
            </div>
            <div className="mt-0.5 font-medium">
              {parsed.derived.ok && parsed.totalRes.ok ? (
                parsed.derived.total === parsed.totalRes.paise ? (
                  <span className="text-[#0a684e]">Exact match ({parsed.derived.total} paise)</span>
                ) : (
                  <span className="text-red-700">Mismatch against total ({parsed.totalRes.paise} paise)</span>
                )
              ) : (
                <span className="text-slate-500">Enter valid amounts for all milestones</span>
              )}
            </div>
          </div>
        </div>

        <div className="space-y-3 border-t pt-5">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-slate-900">Milestones ({milestones.length} / 10)</h2>
            <button
              type="button"
              onClick={addMilestone}
              disabled={milestones.length >= 10}
              className="btn-secondary !px-3 !py-1.5 text-xs"
            >
              <Plus className="h-3.5 w-3.5" /> Add milestone
            </button>
          </div>

          {milestones.map((m, idx) => (
            <div key={idx} className="rounded-xl border border-slate-200 bg-slate-50/70 p-4">
              <div className="mb-3 flex items-center justify-between">
                <span className="text-xs font-bold uppercase tracking-wider text-slate-700">M{idx + 1}</span>
                {milestones.length > 1 && (
                  <button
                    type="button"
                    onClick={() => removeMilestone(idx)}
                    aria-label={`Remove milestone M${idx + 1}`}
                    className="text-xs text-red-700 hover:underline inline-flex items-center gap-1"
                  >
                    <Trash2 className="h-3.5 w-3.5" /> Remove
                  </button>
                )}
              </div>
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
                <div>
                  <label htmlFor={`m-amt-${idx}`} className="mb-1 block text-[11px] font-semibold text-slate-600">
                    Amount (INR)
                  </label>
                  <input
                    id={`m-amt-${idx}`}
                    inputMode="decimal"
                    placeholder="3000"
                    className="input-field tabular"
                    value={m.amountInr}
                    onChange={(e) => updateMilestone(idx, { amountInr: e.target.value })}
                    required
                  />
                </div>
                <div>
                  <label htmlFor={`m-mode-${idx}`} className="mb-1 block text-[11px] font-semibold text-slate-600">
                    Verification Mode
                  </label>
                  <select
                    id={`m-mode-${idx}`}
                    className="input-field"
                    value={m.verificationMode}
                    onChange={(e) => updateMilestone(idx, { verificationMode: e.target.value as VerificationMode })}
                  >
                    <option value="IN_PERSON_QR">In-person 120s QR</option>
                    <option value="SHIPPED_PARCEL">Shipped parcel (AWB + inspection)</option>
                  </select>
                </div>
                <div>
                  <label htmlFor={`m-due-${idx}`} className="mb-1 block text-[11px] font-semibold text-slate-600">
                    Target Due Date (Informational)
                  </label>
                  <input
                    id={`m-due-${idx}`}
                    type="datetime-local"
                    className="input-field"
                    value={m.dueLocal}
                    onChange={(e) => updateMilestone(idx, { dueLocal: e.target.value })}
                    required
                  />
                </div>
              </div>
              {m.verificationMode === 'SHIPPED_PARCEL' && (
                <div className="mt-3">
                  <label htmlFor={`m-window-${idx}`} className="mb-1 block text-[11px] font-semibold text-slate-600">
                    Locked Inspection Window (immutable after acceptance)
                  </label>
                  <select
                    id={`m-window-${idx}`}
                    className="input-field"
                    value={m.inspectionWindowSeconds}
                    onChange={(e) => updateMilestone(idx, { inspectionWindowSeconds: Number(e.target.value) })}
                  >
                    <option value={86400}>24 hours</option>
                    <option value={172800}>48 hours (default)</option>
                    <option value={259200}>72 hours</option>
                    <option value={604800}>7 days</option>
                  </select>
                  <p className="mt-1 text-[11px] text-slate-500">
                    Starts only after courier reports DELIVERED. Shorter demo windows require <code>SHIPMENT_ALLOW_SHORT_INSPECTION=true</code> on the backend.
                  </p>
                </div>
              )}
              <div className="mt-3">
                <label htmlFor={`m-crit-${idx}`} className="mb-1 block text-[11px] font-semibold text-slate-600">
                  Acceptance Criteria (1–500 chars)
                </label>
                <input
                  id={`m-crit-${idx}`}
                  maxLength={500}
                  placeholder="Receive 30 sealed crates"
                  className="input-field"
                  value={m.criteria}
                  onChange={(e) => updateMilestone(idx, { criteria: e.target.value })}
                  required
                />
              </div>
            </div>
          ))}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-[11px] text-slate-600">
          <span>Idempotency-Key: <code className="font-mono text-slate-800">{operationKey}</code></span>
          <button
            type="button"
            onClick={() => setOperationKey(newOperationKey())}
            disabled={busy}
            className="font-semibold text-[#0a684e] hover:underline"
          >
            New key
          </button>
        </div>

        {error && (
          <div role="alert" className="rounded-lg border border-red-200 bg-red-50 px-3 py-2.5 text-xs font-medium text-red-800">
            {error}
          </div>
        )}

        <div className="flex justify-end gap-3 border-t pt-4">
          <Link href="/" className="btn-secondary">Cancel</Link>
          <button type="submit" disabled={busy} className="btn-primary">
            {busy ? 'Creating contract…' : 'Create contract'}
          </button>
        </div>
      </form>
    </div>
  );
}
