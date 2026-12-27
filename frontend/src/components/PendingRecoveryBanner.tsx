'use client';

import React from 'react';
import Link from 'next/link';
import { AlertTriangle, ArrowRight } from 'lucide-react';
import { useAuth } from '@/lib/authContext';

export function PendingRecoveryBanner() {
  const { pendingRefs, online } = useAuth();
  if (pendingRefs.length === 0) return null;

  return (
    <div
      role="status"
      className="mb-6 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950"
    >
      <div className="flex items-center gap-2.5">
        <AlertTriangle className="h-4 w-4 shrink-0 text-amber-700" />
        <div>
          <span className="font-semibold">
            {pendingRefs.length} pending confirmation{pendingRefs.length > 1 ? 's' : ''}
          </span>
          <span className="ml-2 text-amber-900">
            {online
              ? 'Do not send a new payment key. Check the original operation ID first.'
              : 'You are offline. Polling is paused until connectivity returns.'}
          </span>
        </div>
      </div>
      <Link href="/recovery" className="inline-flex items-center gap-1 font-semibold text-amber-900 underline underline-offset-2">
        Inspect recovery
        <ArrowRight className="h-3.5 w-3.5" />
      </Link>
    </div>
  );
}
