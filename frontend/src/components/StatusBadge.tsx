import React from 'react';

type BadgeTone = 'neutral' | 'emerald' | 'blue' | 'amber' | 'red';

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral: 'bg-slate-100 text-slate-700 border-slate-200',
  emerald: 'bg-[#e6f4ef] text-[#0a684e] border-[#b7e0d2]',
  blue: 'bg-[#e8f0fe] text-[#1d4ed8] border-[#c3d6fc]',
  amber: 'bg-[#fef3c7] text-[#92400e] border-[#fcd34d]',
  red: 'bg-[#fee4e2] text-[#b42318] border-[#fecdca]',
};

const STATUS_TONE: Record<string, BadgeTone> = {
  CREATED: 'neutral',
  ACCEPTED: 'blue',
  ACTIVE: 'blue',
  CLOSED: 'emerald',
  PENDING: 'neutral',
  SUBMITTED: 'amber',
  IN_TRANSIT: 'blue',
  DELIVERED_PENDING_INSPECTION: 'amber',
  DISPUTED: 'red',
  RELEASED: 'emerald',
  REFUNDED: 'blue',
  IN_PERSON_QR: 'neutral',
  SHIPPED_PARCEL: 'blue',
  DELIVERED: 'emerald',
  LOST: 'red',
  RTO: 'red',
  CLIENT_CONFIRM: 'emerald',
  AUTO_RELEASE: 'amber',
  OPEN: 'red',
  RESOLVED: 'emerald',
  DELIVERY: 'amber',
  GENERAL: 'neutral',
  FUND: 'blue',
  RELEASE: 'emerald',
  REFUND: 'amber',
};

export function StatusBadge({ label, tone }: { label: string; tone?: BadgeTone }) {
  const effectiveTone = tone ?? STATUS_TONE[label] ?? 'neutral';
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-semibold tracking-wide ${TONE_CLASSES[effectiveTone]}`}
    >
      {label}
    </span>
  );
}
