'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { useParams } from 'next/navigation';
import Link from 'next/link';
import {
  ArrowLeft,
  CheckCircle2,
  LockKeyhole,
  QrCode,
  RefreshCw,
  AlertTriangle,
  ShieldCheck,
  Scale,
  Send,
  Package,
  Truck,
  Clock,
} from 'lucide-react';
import {
  ApiClientError,
  isUncertainOutcomeError,
  newOperationKey,
  splitGridApi,
} from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { formatPaiseToInr } from '@/lib/money';
import {
  PROOF_TOKEN_REGEX,
  type Contract,
  type DisputeReason,
  type Milestone,
  type Proof,
  type Receipt,
  type Transfer,
} from '@/lib/types';
import { StatusBadge } from '@/components/StatusBadge';
import { ConfirmDialog } from '@/components/ConfirmDialog';
import { QrDisplay } from '@/components/QrDisplay';
import { QrScanner } from '@/components/QrScanner';

const LIFECYCLE_STEPS = ['CREATED', 'ACCEPTED', 'ACTIVE', 'CLOSED'] as const;

function InspectionCountdown({ expiresAt }: { expiresAt: string }) {
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, []);
  const remainingSec = Math.max(0, Math.ceil((Date.parse(expiresAt) - nowMs) / 1000));
  if (remainingSec <= 0) {
    return <span className="font-semibold text-[#0a684e]">Window expired — eligible for automatic release</span>;
  }
  const hrs = Math.floor(remainingSec / 3600);
  const mins = Math.floor((remainingSec % 3600) / 60);
  const secs = remainingSec % 60;
  const formatted = hrs > 0 ? `${hrs}h ${mins}m ${secs}s` : mins > 0 ? `${mins}m ${secs}s` : `${secs}s`;
  return <span className="font-mono font-semibold text-amber-900 tabular">{formatted} remaining</span>;
}

export default function ContractDetailPage() {
  const { id } = useParams<{ id: string }>();
  const { session, trackPending, resolvePending } = useAuth();

  const [contract, setContract] = useState<Contract | null>(null);
  const [transfers, setTransfers] = useState<Transfer[]>([]);
  const [lastChecked, setLastChecked] = useState<string | null>(null);
  const [stale, setStale] = useState(false);
  const [loading, setLoading] = useState(true);
  const [bannerError, setBannerError] = useState<string | null>(null);
  const [bannerSuccess, setBannerSuccess] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState<string | null>(null);

  // Worker in-memory proof tokens keyed by milestoneId (never stored persistently).
  const [issuedProofs, setIssuedProofs] = useState<Record<string, Proof>>({});

  // Fund modal state
  const [fundDialogOpen, setFundDialogOpen] = useState(false);
  const [fundKey, setFundKey] = useState('');

  // Verify modal state (client)
  const [verifyMilestone, setVerifyMilestone] = useState<Milestone | null>(null);
  const [verifyTokenInput, setVerifyTokenInput] = useState('');
  const [verifyKey, setVerifyKey] = useState('');
  const [verifyConfirmStage, setVerifyConfirmStage] = useState(false);

  // Dispute modal state (client or worker)
  const [disputeMilestone, setDisputeMilestone] = useState<Milestone | null>(null);
  const [disputeReason, setDisputeReason] = useState<DisputeReason>('MISSING_ITEMS');
  const [disputeDetails, setDisputeDetails] = useState('');
  const [disputeKey, setDisputeKey] = useState('');

  // Ship parcel modal state (worker, SHIPPED_PARCEL)
  const [shipMilestone, setShipMilestone] = useState<Milestone | null>(null);
  const [courierName, setCourierName] = useState('India Post');
  const [trackingNumber, setTrackingNumber] = useState('');
  const [dispatchNote, setDispatchNote] = useState('');
  const [shipKey, setShipKey] = useState('');

  // Confirm shipped parcel delivery modal state (client, SHIPPED_PARCEL)
  const [confirmDeliveryMilestone, setConfirmDeliveryMilestone] = useState<Milestone | null>(null);
  const [confirmDeliveryKey, setConfirmDeliveryKey] = useState('');

  // Last receipt retained in memory for same-key inspection
  const [lastReceipt, setLastReceipt] = useState<{ receipt: Receipt; replayed: boolean } | null>(null);

  const [refreshTick, setRefreshTick] = useState(0);

  const loadContract = useCallback(() => {
    setRefreshTick((t) => t + 1);
  }, []);

  useEffect(() => {
    if (!session || !id) return;
    let cancelled = false;
    (async () => {
      try {
        const [cRes, tRes] = await Promise.all([
          splitGridApi.getContract(session.accessToken, id),
          splitGridApi.listTransactions(session.accessToken, id, 50),
        ]);
        if (cancelled) return;
        setContract(cRes.data);
        setTransfers(tRes.data.items);
        setLastChecked(new Date().toISOString());
        setStale(false);
      } catch (err) {
        if (cancelled) return;
        setStale(true);
        setBannerError(err instanceof ApiClientError ? `${err.message} (${err.code})` : 'Failed to fetch authoritative contract state.');
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [session, id, refreshTick]);

  if (!session) {
    return (
      <div className="card p-8 text-center">
        <p className="text-sm text-slate-700">Sign in to view this contract.</p>
        <Link href="/" className="btn-primary mt-4">Go to sign in</Link>
      </div>
    );
  }

  const handleAccept = async () => {
    if (!contract) return;
    const key = newOperationKey();
    setBusyAction('accept');
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.acceptContract(session.accessToken, contract.id, key);
      await resolvePending(key);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setBannerSuccess('Contract terms accepted. Awaiting client escrow funding.');
      await loadContract();
    } catch (err) {
      await handleCommandError(err, key, contract.id, 'ACCEPT');
    } finally {
      setBusyAction(null);
    }
  };

  const handleFund = async () => {
    if (!contract) return;
    setBusyAction('fund');
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.fundContract(session.accessToken, contract.id, fundKey);
      await resolvePending(fundKey);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setFundDialogOpen(false);
      setBannerSuccess(`Escrow funded (${formatPaiseToInr(contract.totalMinor)}). Tx ${res.data.transactionId}.`);
      await loadContract();
    } catch (err) {
      setFundDialogOpen(false);
      await handleCommandError(err, fundKey, contract.id, 'FUND');
    } finally {
      setBusyAction(null);
    }
  };

  const handleSubmitMilestone = async (m: Milestone) => {
    const key = newOperationKey();
    setBusyAction(`submit-${m.id}`);
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.submitMilestone(session.accessToken, m.id, key);
      await resolvePending(key);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setBannerSuccess(`Milestone M${m.position} submitted. You can now generate a single-use QR proof.`);
      await loadContract();
    } catch (err) {
      await handleCommandError(err, key, m.id, 'SUBMIT');
    } finally {
      setBusyAction(null);
    }
  };

  const handleIssueQr = async (m: Milestone) => {
    setBusyAction(`qr-${m.id}`);
    setBannerError(null);
    try {
      const res = await splitGridApi.issueProofQr(session.accessToken, m.id);
      setIssuedProofs((prev) => ({ ...prev, [m.id]: res.data }));
    } catch (err) {
      setBannerError(err instanceof ApiClientError ? `${err.message} (${err.code})` : 'Failed to issue proof QR.');
    } finally {
      setBusyAction(null);
    }
  };

  const openVerifyModal = (m: Milestone) => {
    setVerifyMilestone(m);
    setVerifyTokenInput('');
    setVerifyKey(newOperationKey());
    setVerifyConfirmStage(false);
    setBannerError(null);
  };

  const proceedToConfirmVerify = () => {
    const trimmed = verifyTokenInput.trim();
    if (!PROOF_TOKEN_REGEX.test(trimmed)) {
      setBannerError('Proof code must be exactly 43 base64url characters.');
      return;
    }
    setBannerError(null);
    setVerifyConfirmStage(true);
  };

  const handleConfirmVerify = async () => {
    if (!verifyMilestone) return;
    const tokenValue = verifyTokenInput.trim();
    const key = verifyKey;
    const milestoneId = verifyMilestone.id;

    setBusyAction(`verify-${milestoneId}`);
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.verifyMilestone(session.accessToken, milestoneId, key, tokenValue);
      await resolvePending(key);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setVerifyMilestone(null);
      setVerifyTokenInput('');
      setVerifyConfirmStage(false);
      setBannerSuccess(
        `${res.replayed ? 'Replayed original receipt: ' : ''}Released ${formatPaiseToInr(res.data.amountMinor ?? 0)} for M${verifyMilestone.position}. Tx ${res.data.transactionId}.`
      );
      await loadContract();
    } catch (err) {
      setVerifyMilestone(null);
      setVerifyConfirmStage(false);
      await handleCommandError(err, key, milestoneId, 'VERIFY', () =>
        splitGridApi.verifyMilestone(session.accessToken, milestoneId, key, tokenValue)
      );
    } finally {
      setBusyAction(null);
    }
  };

  const openDisputeModal = (m: Milestone) => {
    setDisputeMilestone(m);
    setDisputeReason('MISSING_ITEMS');
    setDisputeDetails('');
    setDisputeKey(newOperationKey());
    setBannerError(null);
  };

  const handleOpenDispute = async () => {
    if (!disputeMilestone) return;
    const cleanDetails = disputeDetails.trim();
    if (!cleanDetails || cleanDetails.length > 500) {
      setBannerError('Dispute details (1 to 500 chars) are required.');
      return;
    }
    setBusyAction(`dispute-${disputeMilestone.id}`);
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.openDispute(
        session.accessToken,
        disputeMilestone.id,
        disputeKey,
        disputeReason,
        cleanDetails
      );
      await resolvePending(disputeKey);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setDisputeMilestone(null);
      setBannerSuccess(`Dispute opened on M${disputeMilestone.position} and unused proof revoked. Funds remain frozen in escrow.`);
      await loadContract();
    } catch (err) {
      setDisputeMilestone(null);
      await handleCommandError(err, disputeKey, disputeMilestone.id, 'DISPUTE');
    } finally {
      setBusyAction(null);
    }
  };

  const openShipModal = (m: Milestone) => {
    setShipMilestone(m);
    setCourierName('India Post');
    setTrackingNumber('');
    setDispatchNote('');
    setShipKey(newOperationKey());
    setBannerError(null);
  };

  const handleShipMilestone = async () => {
    if (!shipMilestone) return;
    const cleanCourier = courierName.trim();
    const cleanTracking = trackingNumber.trim();
    const cleanNote = dispatchNote.trim();
    if (!cleanCourier || cleanCourier.length > 80) {
      setBannerError('Courier name must be 1 to 80 characters.');
      return;
    }
    if (cleanTracking.length < 3 || cleanTracking.length > 80) {
      setBannerError('AWB / tracking number must be 3 to 80 characters.');
      return;
    }
    const key = shipKey;
    const milestoneId = shipMilestone.id;
    const payload = {
      courierName: cleanCourier,
      trackingNumber: cleanTracking,
      ...(cleanNote ? { dispatchNote: cleanNote } : {}),
    };
    setBusyAction(`ship-${milestoneId}`);
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.shipMilestone(session.accessToken, milestoneId, key, payload);
      await resolvePending(key);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setShipMilestone(null);
      setBannerSuccess(`Parcel dispatched for M${shipMilestone.position} (${cleanCourier} · ${cleanTracking}). Awaiting courier delivery event.`);
      await loadContract();
    } catch (err) {
      setShipMilestone(null);
      await handleCommandError(err, key, milestoneId, 'SHIP', () =>
        splitGridApi.shipMilestone(session.accessToken, milestoneId, key, payload)
      );
    } finally {
      setBusyAction(null);
    }
  };

  const openConfirmDeliveryModal = (m: Milestone) => {
    setConfirmDeliveryMilestone(m);
    setConfirmDeliveryKey(newOperationKey());
    setBannerError(null);
  };

  const handleConfirmDelivery = async () => {
    if (!confirmDeliveryMilestone) return;
    const key = confirmDeliveryKey;
    const milestoneId = confirmDeliveryMilestone.id;
    setBusyAction(`confirm-${milestoneId}`);
    setBannerError(null);
    setBannerSuccess(null);
    try {
      const res = await splitGridApi.confirmDelivery(session.accessToken, milestoneId, key);
      await resolvePending(key);
      setLastReceipt({ receipt: res.data, replayed: res.replayed });
      setConfirmDeliveryMilestone(null);
      setBannerSuccess(
        `${res.replayed ? 'Replayed original receipt: ' : ''}Confirmed delivery and released ${formatPaiseToInr(res.data.amountMinor ?? 0)} for M${confirmDeliveryMilestone.position}. Tx ${res.data.transactionId}.`
      );
      await loadContract();
    } catch (err) {
      setConfirmDeliveryMilestone(null);
      await handleCommandError(err, key, milestoneId, 'CONFIRM_DELIVERY', () =>
        splitGridApi.confirmDelivery(session.accessToken, milestoneId, key)
      );
    } finally {
      setBusyAction(null);
    }
  };

  const handleCommandError = async (
    err: unknown,
    operationId: string,
    resourceId: string,
    commandType: 'ACCEPT' | 'FUND' | 'SUBMIT' | 'VERIFY' | 'SHIP' | 'CONFIRM_DELIVERY' | 'DISPUTE',
    replayFn?: () => Promise<unknown>
  ) => {
    if (isUncertainOutcomeError(err)) {
      setStale(true);
      await trackPending(
        { operationId, resourceId, commandType },
        replayFn ? { operationId, label: `${commandType} (${resourceId.slice(0, 8)}…)`, replay: replayFn } : undefined
      );
      setBannerError(
        `Pending confirmation (${err.code}). Do NOT submit a new key! Record operation ID ${operationId} and inspect Recovery.`
      );
    } else if (err instanceof ApiClientError) {
      setBannerError(`${err.message} (${err.code})${err.requestId ? ` · req ${err.requestId.slice(0, 8)}` : ''}`);
    } else {
      setBannerError('Unexpected network error. Check Recovery before repeating any payment.');
    }
  };

  const isClientOwner = contract && session.role === 'CLIENT' && contract.clientId === session.userId;
  const isAssignedWorker = contract && session.role === 'WORKER' && contract.workerId === session.userId;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <Link href="/" className="inline-flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-slate-900">
            <ArrowLeft className="h-3.5 w-3.5" /> Back to {session.role === 'ADMIN' ? 'disputes' : 'dashboard'}
          </Link>
          <div className="mt-2 flex flex-wrap items-center gap-3">
            <h1 className="text-2xl font-bold tracking-tight text-slate-900">
              {contract ? contract.title : loading ? 'Loading contract…' : 'Contract unavailable'}
            </h1>
            {contract && <StatusBadge label={contract.status} />}
            {stale && <StatusBadge label="STALE DISPLAY" tone="amber" />}
          </div>
          {contract && (
            <p className="mt-1 font-mono text-xs text-slate-500">
              {contract.id} · Last verified {lastChecked ? `${lastChecked.slice(11, 19)}Z` : '—'}
            </p>
          )}
        </div>
        <button type="button" onClick={loadContract} disabled={loading} className="btn-secondary">
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          Refresh state
        </button>
      </div>

      {bannerSuccess && (
        <div role="status" className="flex items-start gap-2 rounded-xl border border-[#b7e0d2] bg-[#e6f4ef] px-4 py-3 text-sm text-[#0a684e]">
          <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" />
          <div className="break-all">{bannerSuccess}</div>
        </div>
      )}

      {bannerError && (
        <div role="alert" className="flex items-start gap-2 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-amber-700" />
          <div className="break-all">{bannerError}</div>
        </div>
      )}

      {lastReceipt && (
        <div className="card flex flex-wrap items-center justify-between gap-2 bg-slate-50 px-4 py-3 text-xs text-slate-700">
          <div className="space-y-0.5">
            <span className="font-semibold text-slate-900">
              Latest Receipt {lastReceipt.replayed ? '(Idempotency-Replayed: true)' : '(Committed)'}
            </span>
            <div className="font-mono">
              op={lastReceipt.receipt.operationId}
              {lastReceipt.receipt.transactionId ? ` · tx=${lastReceipt.receipt.transactionId}` : ''}
              {lastReceipt.receipt.kind ? ` · ${lastReceipt.receipt.kind}` : ''}
            </div>
          </div>
          <Link href="/recovery" className="font-semibold text-[#0a684e] hover:underline">
            Verify operation ID
          </Link>
        </div>
      )}

      {contract && (
        <>
          {/* Summary & Lifecycle */}
          <div className="card p-5 space-y-5">
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
              <div>
                <div className="text-xs font-medium text-slate-500">Agreed Total</div>
                <div className="mt-1 text-2xl font-bold text-slate-900 tabular">{formatPaiseToInr(contract.totalMinor)}</div>
              </div>
              <div>
                <div className="text-xs font-medium text-slate-500">Currently Held in Escrow</div>
                <div className="mt-1 text-2xl font-bold text-[#1d4ed8] tabular">{formatPaiseToInr(contract.escrowMinor)}</div>
              </div>
              <div className="flex flex-col items-start justify-center sm:items-end gap-2">
                {isAssignedWorker && contract.status === 'CREATED' && (
                  <button
                    type="button"
                    onClick={handleAccept}
                    disabled={busyAction !== null}
                    className="btn-primary"
                  >
                    <ShieldCheck className="h-4 w-4" />
                    {busyAction === 'accept' ? 'Accepting…' : 'Accept immutable terms'}
                  </button>
                )}
                {isClientOwner && contract.status === 'ACCEPTED' && (
                  <button
                    type="button"
                    onClick={() => {
                      setFundKey(newOperationKey());
                      setFundDialogOpen(true);
                    }}
                    disabled={busyAction !== null}
                    className="btn-primary"
                  >
                    <LockKeyhole className="h-4 w-4" />
                    Fund full escrow ({formatPaiseToInr(contract.totalMinor)})
                  </button>
                )}
              </div>
            </div>

            <div className="grid grid-cols-4 gap-2" aria-label="Contract lifecycle">
              {LIFECYCLE_STEPS.map((step, i) => {
                const curIdx = LIFECYCLE_STEPS.indexOf(contract.status);
                const done = i <= curIdx;
                return (
                  <div
                    key={step}
                    className={`rounded-lg border px-3 py-2 text-center text-[11px] font-semibold ${
                      done ? 'border-[#b7e0d2] bg-[#e6f4ef] text-[#0a684e]' : 'border-slate-200 bg-slate-50 text-slate-400'
                    }`}
                  >
                    {step}
                  </div>
                );
              })}
            </div>

            <div className="grid grid-cols-1 gap-2 border-t pt-3 text-xs text-slate-500 sm:grid-cols-2">
              <div>Client UUID: <code className="font-mono text-slate-700">{contract.clientId}</code></div>
              <div>Worker UUID: <code className="font-mono text-slate-700">{contract.workerId}</code></div>
            </div>
          </div>

          {/* Milestones */}
          <section className="space-y-4" aria-labelledby="milestones-heading">
            <h2 id="milestones-heading" className="text-lg font-semibold text-slate-900">
              Milestones
            </h2>
            {contract.milestones.map((m) => {
              const proof = issuedProofs[m.id];
              const isShippedMode = m.verificationMode === 'SHIPPED_PARCEL';
              const isQrMode = !isShippedMode;
              const disputable =
                m.status === 'SUBMITTED' || m.status === 'IN_TRANSIT' || m.status === 'DELIVERED_PENDING_INSPECTION';
              return (
                <div key={m.id} className="card p-5">
                  <div className="flex flex-col justify-between gap-4 md:flex-row md:items-start">
                    <div className="space-y-1.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="rounded bg-slate-900 px-2 py-0.5 text-xs font-bold text-white">
                          M{m.position}
                        </span>
                        <StatusBadge label={m.status} />
                        <StatusBadge label={isShippedMode ? 'SHIPPED_PARCEL' : 'IN_PERSON_QR'} />
                        <span className="text-xs text-slate-500">
                          Target: {m.dueAt.slice(0, 10)} (informational)
                        </span>
                      </div>
                      <p className="text-sm font-medium text-slate-900">{m.criteria}</p>
                      <p className="font-mono text-[11px] text-slate-500">{m.id}</p>
                      {isShippedMode && m.inspectionWindowSeconds && (
                        <p className="text-[11px] text-slate-600">
                          Locked inspection window: <span className="font-semibold">{Math.round(m.inspectionWindowSeconds / 3600) >= 1 ? `${Math.round(m.inspectionWindowSeconds / 3600)}h` : `${m.inspectionWindowSeconds}s`}</span> (agreed in contract terms)
                        </p>
                      )}
                      {m.status === 'DISPUTED' && (
                        <p className="text-xs font-medium text-red-700">
                          Funds held inside escrow pending admin review (case {m.disputeId?.slice(0, 8)}…). Other milestones stay independent.
                        </p>
                      )}
                    </div>

                    <div className="flex flex-col items-start gap-2.5 md:items-end">
                      <div className="text-xl font-bold text-slate-900 tabular">{formatPaiseToInr(m.amountMinor)}</div>
                      <div className="flex flex-wrap gap-2">
                        {isAssignedWorker && contract.status === 'ACTIVE' && isQrMode && m.status === 'PENDING' && (
                          <button
                            type="button"
                            onClick={() => handleSubmitMilestone(m)}
                            disabled={busyAction !== null}
                            className="btn-primary text-xs"
                          >
                            <Send className="h-3.5 w-3.5" />
                            {busyAction === `submit-${m.id}` ? 'Submitting…' : 'Submit delivery'}
                          </button>
                        )}
                        {isAssignedWorker && contract.status === 'ACTIVE' && isShippedMode && m.status === 'PENDING' && (
                          <button
                            type="button"
                            onClick={() => openShipModal(m)}
                            disabled={busyAction !== null}
                            className="btn-primary text-xs"
                          >
                            <Package className="h-3.5 w-3.5" />
                            Dispatch & add tracking
                          </button>
                        )}
                        {isAssignedWorker && contract.status === 'ACTIVE' && isQrMode && m.status === 'SUBMITTED' && (
                          <button
                            type="button"
                            onClick={() => handleIssueQr(m)}
                            disabled={busyAction !== null}
                            className="btn-primary text-xs"
                          >
                            <QrCode className="h-3.5 w-3.5" />
                            {busyAction === `qr-${m.id}` ? 'Generating…' : proof ? 'Rotate QR' : 'Issue delivery QR'}
                          </button>
                        )}
                        {isClientOwner && contract.status === 'ACTIVE' && isQrMode && m.status === 'SUBMITTED' && (
                          <button
                            type="button"
                            onClick={() => openVerifyModal(m)}
                            disabled={busyAction !== null}
                            className="btn-primary text-xs"
                          >
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            Verify & release
                          </button>
                        )}
                        {isClientOwner && contract.status === 'ACTIVE' && isShippedMode && m.status === 'DELIVERED_PENDING_INSPECTION' && (
                          <button
                            type="button"
                            onClick={() => openConfirmDeliveryModal(m)}
                            disabled={busyAction !== null}
                            className="btn-primary text-xs"
                          >
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            Confirm delivery & release
                          </button>
                        )}
                        {(isClientOwner || isAssignedWorker) && contract.status === 'ACTIVE' && disputable && (
                          <button
                            type="button"
                            onClick={() => openDisputeModal(m)}
                            disabled={busyAction !== null}
                            className="btn-secondary text-xs text-red-700 border-red-200 hover:bg-red-50"
                          >
                            <Scale className="h-3.5 w-3.5" />
                            Dispute
                          </button>
                        )}
                      </div>
                    </div>
                  </div>

                  {isAssignedWorker && isQrMode && m.status === 'SUBMITTED' && proof && (
                    <QrDisplay
                      token={proof.token}
                      expiresAt={proof.expiresAt}
                      milestonePosition={m.position}
                      onRotate={() => handleIssueQr(m)}
                      rotating={busyAction === `qr-${m.id}`}
                    />
                  )}

                  {m.shipment && (
                    <div className="mt-4 rounded-xl border border-slate-200 bg-slate-50/80 p-4 text-xs text-slate-700 space-y-2">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2 font-semibold text-slate-900">
                          <Truck className="h-4 w-4 text-[#1d4ed8]" />
                          <span>{m.shipment.courierName}</span>
                          <span className="font-mono text-slate-600">{m.shipment.trackingNumber}</span>
                        </div>
                        <div className="flex flex-wrap items-center gap-2">
                          <StatusBadge label={m.shipment.deliveryStatus} />
                          {m.shipment.releaseSource && <StatusBadge label={m.shipment.releaseSource} />}
                        </div>
                      </div>
                      {m.shipment.dispatchNote && (
                        <p className="text-slate-600">Packing note: {m.shipment.dispatchNote}</p>
                      )}
                      <div className="flex flex-wrap gap-x-6 gap-y-1 text-[11px] text-slate-500">
                        <span>Dispatched: {m.shipment.dispatchedAt.slice(0, 19).replace('T', ' ')}Z</span>
                        {m.shipment.deliveredAt && (
                          <span>Delivered: {m.shipment.deliveredAt.slice(0, 19).replace('T', ' ')}Z</span>
                        )}
                        {m.shipment.confirmedAt && (
                          <span>Released: {m.shipment.confirmedAt.slice(0, 19).replace('T', ' ')}Z</span>
                        )}
                      </div>
                      {m.status === 'DELIVERED_PENDING_INSPECTION' && m.shipment.inspectionExpiresAt && (
                        <div className="flex flex-wrap items-center gap-2 rounded-lg border border-amber-300 bg-amber-50 px-3 py-2 text-amber-950">
                          <Clock className="h-3.5 w-3.5 shrink-0 text-amber-700" />
                          <span>
                            Inspection window: <InspectionCountdown expiresAt={m.shipment.inspectionExpiresAt} /> (auto-releases after expiry if no dispute is opened).
                          </span>
                        </div>
                      )}
                      {(m.shipment.deliveryStatus === 'LOST' || m.shipment.deliveryStatus === 'RTO') && m.status === 'IN_TRANSIT' && (
                        <div className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 font-medium text-red-800">
                          Courier reported <strong>{m.shipment.deliveryStatus}</strong>. Auto-release timer is blocked — open a dispute to freeze and request Admin review/refund.
                        </div>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </section>

          {/* Contract Transfers */}
          <section className="card overflow-hidden">
            <div className="border-b px-5 py-4">
              <h2 className="text-base font-semibold text-slate-900">Posted Transfers for This Contract</h2>
            </div>
            {transfers.length === 0 ? (
              <div className="px-5 py-8 text-center text-xs text-slate-500">
                No ledger transfers posted yet. Fund escrow once accepted to reserve funds.
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead className="border-b bg-slate-50 text-xs font-semibold uppercase tracking-wide text-slate-500">
                    <tr>
                      <th className="px-5 py-3">Kind</th>
                      <th className="px-5 py-3">Transaction ID</th>
                      <th className="px-5 py-3">Recorded (UTC)</th>
                      <th className="px-5 py-3 text-right">Amount</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y">
                    {transfers.map((t) => (
                      <tr key={t.transactionId}>
                        <td className="px-5 py-3"><StatusBadge label={t.kind} /></td>
                        <td className="px-5 py-3 font-mono text-xs text-slate-700">{t.transactionId}</td>
                        <td className="px-5 py-3 text-xs text-slate-500 tabular">{t.createdAt.slice(0, 19).replace('T', ' ')}Z</td>
                        <td className="px-5 py-3 text-right font-semibold text-slate-900 tabular">{formatPaiseToInr(t.amountMinor)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}

      {/* Fund Confirmation Dialog */}
      <ConfirmDialog
        open={fundDialogOpen && contract !== null}
        title="Fund Full Contract Escrow"
        description="Moves the entire agreed amount from your simulated wallet into the contract escrow."
        confirmLabel={contract ? `Confirm funding ${formatPaiseToInr(contract.totalMinor)}` : 'Confirm'}
        busy={busyAction === 'fund'}
        onCancel={() => busyAction !== 'fund' && setFundDialogOpen(false)}
        onConfirm={handleFund}
      >
        {contract && (
          <div className="space-y-2 rounded-lg border bg-slate-50 p-3 text-xs text-slate-700">
            <div><strong>Contract:</strong> {contract.title}</div>
            <div><strong>Amount:</strong> <span className="font-semibold tabular">{formatPaiseToInr(contract.totalMinor)}</span> ({contract.totalMinor} paise)</div>
            <div><strong>Idempotency-Key:</strong> <code className="font-mono">{fundKey}</code></div>
          </div>
        )}
      </ConfirmDialog>

      {/* Verify & Release Dialog (2-step: scan/paste -> explicit confirm) */}
      <ConfirmDialog
        open={verifyMilestone !== null && contract !== null}
        title={verifyConfirmStage ? 'Confirm and Release Payment' : `Verify Delivery Proof · M${verifyMilestone?.position ?? ''}`}
        description={
          verifyConfirmStage
            ? 'Review the exact recipient and amount below. Confirming atomically consumes the proof token and releases funds.'
            : 'Scan the worker QR code or paste the 43-character token. Scanning alone never sends money.'
        }
        confirmLabel={
          verifyConfirmStage && verifyMilestone
            ? `Confirm & release ${formatPaiseToInr(verifyMilestone.amountMinor)}`
            : 'Review release terms'
        }
        busy={busyAction?.startsWith('verify-') ?? false}
        onCancel={() => {
          if (busyAction?.startsWith('verify-')) return;
          setVerifyMilestone(null);
          setVerifyTokenInput('');
          setVerifyConfirmStage(false);
        }}
        onConfirm={verifyConfirmStage ? handleConfirmVerify : proceedToConfirmVerify}
      >
        {verifyMilestone && contract && (
          <div className="space-y-4">
            <div className="rounded-lg border bg-slate-50 p-3 text-xs text-slate-700 space-y-1">
              <div><strong>Contract:</strong> {contract.title}</div>
              <div><strong>Recipient Worker:</strong> <code className="font-mono">{contract.workerId}</code></div>
              <div><strong>Criteria:</strong> {verifyMilestone.criteria}</div>
              <div><strong>Exact Release Amount:</strong> <span className="font-bold text-[#0a684e] tabular">{formatPaiseToInr(verifyMilestone.amountMinor)}</span> ({verifyMilestone.amountMinor} paise)</div>
              <div><strong>Operation Key:</strong> <code className="font-mono">{verifyKey}</code></div>
            </div>

            {!verifyConfirmStage ? (
              <div className="space-y-3">
                <QrScanner onTokenDetected={(t) => setVerifyTokenInput(t)} />
                <div>
                  <label htmlFor="proof-paste-input" className="mb-1.5 block text-xs font-semibold text-slate-700">
                    Paste 43-character delivery proof token (camera-free path)
                  </label>
                  <input
                    id="proof-paste-input"
                    type="password"
                    autoComplete="off"
                    placeholder="43 base64url characters"
                    className="input-field font-mono text-xs"
                    value={verifyTokenInput}
                    onChange={(e) => setVerifyTokenInput(e.target.value)}
                  />
                  <p className="mt-1 text-[11px] text-slate-500">
                    Masked for screen privacy. Token is never stored in browser storage, URLs, or receipts.
                  </p>
                </div>
              </div>
            ) : (
              <div className="rounded-lg border border-[#b7e0d2] bg-[#e6f4ef] px-3 py-2.5 text-xs text-[#0a684e]">
                Proof format verified. Clicking <strong>Confirm & release</strong> commits one serializable ledger transfer.
              </div>
            )}
          </div>
        )}
      </ConfirmDialog>

      {/* Dispatch Parcel Dialog (Worker, SHIPPED_PARCEL) */}
      <ConfirmDialog
        open={shipMilestone !== null}
        title={`Dispatch Parcel · M${shipMilestone?.position ?? ''}`}
        description="Record courier details and AWB/tracking number. The inspection window starts only when courier delivery is confirmed."
        confirmLabel="Mark IN_TRANSIT"
        busy={busyAction?.startsWith('ship-') ?? false}
        onCancel={() => !busyAction?.startsWith('ship-') && setShipMilestone(null)}
        onConfirm={handleShipMilestone}
      >
        {shipMilestone && (
          <div className="space-y-3">
            <div>
              <label htmlFor="ship-courier" className="mb-1 block text-xs font-semibold text-slate-700">
                Courier / Postal Service
              </label>
              <input
                id="ship-courier"
                maxLength={80}
                className="input-field"
                value={courierName}
                onChange={(e) => setCourierName(e.target.value)}
                placeholder="India Post / BlueDart / Delhivery"
                required
              />
            </div>
            <div>
              <label htmlFor="ship-tracking" className="mb-1 block text-xs font-semibold text-slate-700">
                AWB / Tracking Number (3–80 chars)
              </label>
              <input
                id="ship-tracking"
                maxLength={80}
                className="input-field font-mono text-xs"
                value={trackingNumber}
                onChange={(e) => setTrackingNumber(e.target.value)}
                placeholder="EK123456789IN"
                required
              />
            </div>
            <div className="rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs text-slate-700">
              <strong>Locked inspection window:</strong>{' '}
              {shipMilestone.inspectionWindowSeconds
                ? Math.round(shipMilestone.inspectionWindowSeconds / 3600) >= 1
                  ? `${Math.round(shipMilestone.inspectionWindowSeconds / 3600)} hours`
                  : `${shipMilestone.inspectionWindowSeconds} seconds`
                : '48 hours (default)'}{' '}
              — set in immutable contract terms and cannot be shortened at dispatch.
            </div>
            <div>
              <label htmlFor="ship-note" className="mb-1 block text-xs font-semibold text-slate-700">
                Dispatch / Packing Note (optional, max 500 chars)
              </label>
              <textarea
                id="ship-note"
                rows={2}
                maxLength={500}
                className="input-field"
                value={dispatchNote}
                onChange={(e) => setDispatchNote(e.target.value)}
                placeholder="Packed in foam box, sealed portrait frame."
              />
            </div>
          </div>
        )}
      </ConfirmDialog>

      {/* Confirm Shipped Parcel Delivery Dialog (Client, SHIPPED_PARCEL) */}
      <ConfirmDialog
        open={confirmDeliveryMilestone !== null && contract !== null}
        title={`Confirm Parcel Delivery · M${confirmDeliveryMilestone?.position ?? ''}`}
        description="Confirm the shipped parcel arrived intact. No 120-second QR is required for SHIPPED_PARCEL milestones."
        confirmLabel={
          confirmDeliveryMilestone
            ? `Confirm & release ${formatPaiseToInr(confirmDeliveryMilestone.amountMinor)}`
            : 'Confirm & release'
        }
        busy={busyAction?.startsWith('confirm-') ?? false}
        onCancel={() => !busyAction?.startsWith('confirm-') && setConfirmDeliveryMilestone(null)}
        onConfirm={handleConfirmDelivery}
      >
        {confirmDeliveryMilestone && contract && (
          <div className="space-y-1.5 rounded-lg border bg-slate-50 p-3 text-xs text-slate-700">
            <div><strong>Contract:</strong> {contract.title}</div>
            <div><strong>Recipient Worker:</strong> <code className="font-mono">{contract.workerId}</code></div>
            {confirmDeliveryMilestone.shipment && (
              <div><strong>Tracking:</strong> {confirmDeliveryMilestone.shipment.courierName} · <code className="font-mono">{confirmDeliveryMilestone.shipment.trackingNumber}</code></div>
            )}
            <div><strong>Exact Release Amount:</strong> <span className="font-bold text-[#0a684e] tabular">{formatPaiseToInr(confirmDeliveryMilestone.amountMinor)}</span> ({confirmDeliveryMilestone.amountMinor} paise)</div>
            <div><strong>Operation Key:</strong> <code className="font-mono">{confirmDeliveryKey}</code></div>
          </div>
        )}
      </ConfirmDialog>

      {/* Open Dispute Dialog */}
      <ConfirmDialog
        open={disputeMilestone !== null}
        title={`Open Dispute · M${disputeMilestone?.position ?? ''}`}
        description="Freezes only this milestone's funds inside escrow and revokes any unused delivery proof code."
        confirmLabel="Open dispute & freeze milestone"
        confirmVariant="danger"
        busy={busyAction?.startsWith('dispute-') ?? false}
        onCancel={() => !busyAction?.startsWith('dispute-') && setDisputeMilestone(null)}
        onConfirm={handleOpenDispute}
      >
        {disputeMilestone && (
          <div className="space-y-4">
            <div>
              <label htmlFor="dispute-reason" className="mb-1.5 block text-xs font-semibold text-slate-700">
                Reason (determines triage queue)
              </label>
              <select
                id="dispute-reason"
                className="input-field"
                value={disputeReason}
                onChange={(e) => setDisputeReason(e.target.value as DisputeReason)}
              >
                <option value="MISSING_ITEMS">MISSING_ITEMS → DELIVERY queue</option>
                <option value="QUALITY">QUALITY → DELIVERY queue</option>
                <option value="OTHER">OTHER → GENERAL queue</option>
              </select>
            </div>
            <div>
              <label htmlFor="dispute-details" className="mb-1.5 block text-xs font-semibold text-slate-700">
                Details (1–500 chars)
              </label>
              <textarea
                id="dispute-details"
                rows={3}
                maxLength={500}
                className="input-field"
                placeholder="Describe missing crates, damage, or issue."
                value={disputeDetails}
                onChange={(e) => setDisputeDetails(e.target.value)}
                required
              />
            </div>
          </div>
        )}
      </ConfirmDialog>
    </div>
  );
}
