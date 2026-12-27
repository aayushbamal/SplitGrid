'use client';

import React from 'react';
import { LockKeyhole, CheckCircle2 } from 'lucide-react';
import { useSectionProgress } from './useScrollProgress';

const QR_MATRIX = [
  1,1,1,1,1,0,1,0,1,1,1,1,1,
  1,0,0,0,1,0,0,0,1,0,0,0,1,
  1,0,1,0,1,0,1,0,1,0,1,0,1,
  1,0,0,0,1,0,1,1,1,0,0,0,1,
  1,1,1,1,1,0,0,0,1,1,1,1,1,
  0,0,0,0,0,0,1,0,0,0,0,0,0,
  1,0,1,1,0,1,1,0,1,1,0,1,0,
  0,0,0,0,0,1,0,1,0,0,1,0,1,
  1,1,1,1,1,0,1,0,1,0,1,1,0,
  1,0,0,0,1,0,0,1,0,1,0,0,1,
  1,0,1,0,1,0,1,1,1,0,1,1,0,
  1,0,0,0,1,0,0,0,1,1,0,1,0,
  1,1,1,1,1,0,1,0,0,0,1,1,1,
];

interface BeatSnapshot {
  client: number;
  escrow: number;
  worker: number;
  label: string;
}

const SNAPSHOTS: BeatSnapshot[] = [
  { client: 10000, escrow: 10000, worker: 0, label: '01 · Reserved' },
  { client: 10000, escrow: 7000, worker: 3000, label: '02 · M1 Released' },
  { client: 10000, escrow: 3000, worker: 7000, label: '03 · M2 Replayed once' },
  { client: 13000, escrow: 0, worker: 7000, label: '04 · Closed clean' },
];

function fmt(n: number) {
  return `₹${n.toLocaleString('en-IN')}`;
}

/**
 * Chapter 02 — Borderless vertical storytelling spine (NO boxed slide deck).
 * As you scroll through each chapter, an emerald hairline draws downward and the
 * floating bottom conservation ribbon interpolates live across the ₹20,000 worked example.
 */
export function SolutionTheater() {
  const { ref, ratio } = useSectionProgress();

  const activeIdx = ratio < 0.28 ? 0 : ratio < 0.52 ? 1 : ratio < 0.76 ? 2 : 3;
  const snap = SNAPSHOTS[activeIdx];

  return (
    <section
      id="how-it-works"
      ref={ref}
      aria-label="How SplitGrid solves every failure step by step"
      className="relative bg-[#eceee9] pb-32 pt-28 text-slate-900"
    >
      <div className="mx-auto max-w-5xl px-6 sm:px-10 lg:px-16">
        {/* Chapter heading floating in open gallery space */}
        <div className="mb-14 max-w-2xl space-y-5">
          <div className="font-mono text-[10px] uppercase tracking-[0.26em] text-[#0a684e]">
            Chapter 02 — One unbreakable path
          </div>
          <h2 className="font-display text-5xl leading-[1.03] tracking-tight text-slate-900 sm:text-6xl lg:text-[68px]">
            So we forced every rupee through <em className="italic text-[#0a684e]">one atomic commit.</em>
          </h2>
          <p className="font-mono text-xs text-slate-500">
            Worked example · Market delivery · Simulated INR (2,000,000 paise)
          </p>
        </div>
      </div>

      {/* Docked sticky conservation strip directly beneath the 64px header — never covers story text */}
      <div
        aria-live="polite"
        className="sticky top-[64px] z-20 mb-16 border-y border-slate-900/10 bg-[#eceee9]/90 backdrop-blur-xl"
      >
        <div className="mx-auto max-w-5xl px-6 py-3 sm:px-10 lg:px-16">
          <div className="mb-1.5 flex flex-wrap items-center justify-between gap-2 font-mono text-[10px] uppercase tracking-[0.16em] text-slate-500">
            <span className="font-semibold text-[#0a684e]">{snap.label}</span>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-0.5 text-[11px] font-semibold normal-case tracking-normal tabular">
              <span className="text-slate-900">Client {fmt(snap.client)}</span>
              <span className="text-[#1d4ed8]">Escrow {fmt(snap.escrow)}</span>
              <span className="text-[#0a684e]">Worker {fmt(snap.worker)}</span>
              <span className="hidden text-slate-500 sm:inline">· 2,000,000 paise</span>
            </div>
          </div>
          <div className="flex h-[4px] w-full overflow-hidden rounded-full bg-slate-900/10">
            <div className="h-full bg-slate-900 transition-all duration-700 ease-out" style={{ width: `${(snap.client / 20000) * 100}%` }} />
            <div className="h-full bg-[#1d4ed8] transition-all duration-700 ease-out" style={{ width: `${(snap.escrow / 20000) * 100}%` }} />
            <div className="h-full bg-[#0a684e] transition-all duration-700 ease-out" style={{ width: `${(snap.worker / 20000) * 100}%` }} />
          </div>
        </div>
      </div>

      <div className="mx-auto max-w-5xl px-6 sm:px-10 lg:px-16">
        {/* Continuous vertical scroll-drawn emerald story spine */}
        <div className="relative pl-10 sm:pl-16">
          {/* Background track */}
          <div aria-hidden="true" className="absolute bottom-4 left-2.5 top-2 w-px bg-slate-900/10 sm:left-4" />
          {/* Live scroll-drawn emerald spine */}
          <div
            aria-hidden="true"
            className="absolute left-2.5 top-2 w-[2px] origin-top bg-gradient-to-b from-[#0a684e] via-[#0a684e] to-[#1d4ed8] transition-all duration-150 sm:left-4"
            style={{ height: `${Math.min(100, Math.round(ratio * 108))}%` }}
          />

          <div className="space-y-32 sm:space-y-44">
            {/* ACT 01 — Reserve */}
            <div className={`relative transition-all duration-700 ${ratio >= 0.04 ? 'translate-y-0 opacity-100' : 'translate-y-8 opacity-35'}`}>
              <span
                aria-hidden="true"
                className={`absolute -left-[34px] top-3 h-3 w-3 rounded-full border-2 border-[#eceee9] transition-colors sm:-left-[54px] sm:h-3.5 sm:w-3.5 ${
                  activeIdx >= 0 ? 'bg-[#0a684e]' : 'bg-slate-300'
                }`}
              />
              <div className="grid grid-cols-1 items-center gap-10 lg:grid-cols-12">
                <div className="space-y-4 lg:col-span-6">
                  <div className="font-mono text-[11px] uppercase tracking-[0.22em] text-[#0a684e]">01 · Reserve</div>
                  <h3 className="font-display text-4xl leading-[1.06] sm:text-5xl">
                    Lock the full price <em className="italic">first.</em>
                  </h3>
                  <p className="max-w-sm text-base leading-relaxed text-slate-600">
                    The worker never starts until ₹10,000 leaves the client wallet and enters a dedicated escrow account.
                  </p>
                </div>
                <div className="lg:col-span-6">
                  <div className="flex items-center justify-between gap-4 border-y border-slate-900/10 py-8">
                    <div>
                      <div className="font-mono text-[10px] uppercase tracking-widest text-slate-500">Client</div>
                      <div className="mt-1 font-mono text-2xl font-semibold text-slate-900 tabular">−₹10,000</div>
                    </div>
                    <svg className="h-8 flex-1" viewBox="0 0 180 24" aria-hidden="true">
                      <line
                        x1="4" y1="12" x2="176" y2="12"
                        stroke="#0a684e" strokeWidth="2" strokeDasharray="6 6"
                        className="animate-dash-flow"
                      />
                    </svg>
                    <div className="flex items-center gap-2 text-right">
                      <LockKeyhole className="h-4 w-4 text-[#1d4ed8]" />
                      <div>
                        <div className="font-mono text-[10px] uppercase tracking-widest text-[#1d4ed8]">Escrow</div>
                        <div className="mt-1 font-mono text-2xl font-semibold text-[#1d4ed8] tabular">₹10,000</div>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            {/* ACT 02 — Single-use QR */}
            <div className={`relative transition-all duration-700 ${ratio >= 0.25 ? 'translate-y-0 opacity-100' : 'translate-y-8 opacity-30'}`}>
              <span
                aria-hidden="true"
                className={`absolute -left-[34px] top-3 h-3 w-3 rounded-full border-2 border-[#eceee9] transition-colors sm:-left-[54px] sm:h-3.5 sm:w-3.5 ${
                  activeIdx >= 1 ? 'bg-[#0a684e]' : 'bg-slate-300'
                }`}
              />
              <div className="grid grid-cols-1 items-center gap-10 lg:grid-cols-12">
                <div className="space-y-4 lg:col-span-6">
                  <div className="font-mono text-[11px] uppercase tracking-[0.22em] text-[#0a684e]">02 · Verify</div>
                  <h3 className="font-display text-4xl leading-[1.06] sm:text-5xl">
                    One QR. One atomic <em className="italic">commit.</em>
                  </h3>
                  <p className="max-w-sm text-base leading-relaxed text-slate-600">
                    The worker presents a 120-second single-use code. Only SHA-256 hits the database; scanning alone never pays.
                  </p>
                </div>
                <div className="flex items-center gap-8 lg:col-span-6 lg:justify-end">
                  <div className="relative p-3">
                    <div className="grid gap-[3px]" style={{ gridTemplateColumns: 'repeat(13, 7px)' }}>
                      {QR_MATRIX.map((bit, idx) => (
                        <span
                          key={idx}
                          className={`h-[7px] w-[7px] rounded-[1px] ${bit ? 'bg-slate-900' : 'bg-transparent'}`}
                        />
                      ))}
                    </div>
                    <div className="animate-scan-beam pointer-events-none absolute inset-x-1 top-3 h-[2px] rounded-full bg-[#0a684e] shadow-[0_0_12px_rgba(10,104,78,0.9)]" />
                  </div>
                  <div className="space-y-1.5 border-l border-slate-900/12 pl-6">
                    <div className="font-mono text-[10px] uppercase tracking-widest text-[#0a684e]">120s TTL · Consumed</div>
                    <div className="font-mono text-3xl font-semibold text-slate-900 tabular">₹3,000</div>
                    <div className="font-mono text-xs text-slate-500">Escrow → Worker</div>
                  </div>
                </div>
              </div>
            </div>

            {/* ACT 03 — Crash recovery & Idempotency */}
            <div className={`relative transition-all duration-700 ${ratio >= 0.48 ? 'translate-y-0 opacity-100' : 'translate-y-8 opacity-30'}`}>
              <span
                aria-hidden="true"
                className={`absolute -left-[34px] top-3 h-3 w-3 rounded-full border-2 border-[#eceee9] transition-colors sm:-left-[54px] sm:h-3.5 sm:w-3.5 ${
                  activeIdx >= 2 ? 'bg-[#0a684e]' : 'bg-slate-300'
                }`}
              />
              <div className="grid grid-cols-1 items-center gap-10 lg:grid-cols-12">
                <div className="space-y-4 lg:col-span-6">
                  <div className="font-mono text-[11px] uppercase tracking-[0.22em] text-[#0a684e]">03 · Recover</div>
                  <h3 className="font-display text-4xl leading-[1.06] sm:text-5xl">
                    Drop the line. Still paid <em className="italic">once.</em>
                  </h3>
                  <p className="max-w-sm text-base leading-relaxed text-slate-600">
                    The HTTP reply vanishes with <span className="font-mono text-sm text-amber-800">503</span>. Querying the exact same key replays the one committed receipt — never a second charge.
                  </p>
                </div>
                <div className="space-y-5 lg:col-span-6">
                  <div className="flex items-center justify-between border-b border-slate-900/12 pb-3 font-mono text-xs">
                    <span className="text-slate-500">Idempotency-Key</span>
                    <span className="font-semibold text-slate-900">4444…4444</span>
                  </div>
                  <div className="flex items-baseline justify-between border-b border-[#0a684e]/25 pb-4">
                    <div className="flex items-center gap-2 text-xs font-semibold text-[#0a684e]">
                      <CheckCircle2 className="h-4 w-4" />
                      <span>Idempotency-Replayed: true</span>
                    </div>
                    <span className="font-mono text-3xl font-semibold text-[#0a684e] tabular">₹4,000</span>
                  </div>
                  <div className="flex items-baseline justify-between opacity-45">
                    <span className="font-mono text-xs line-through text-slate-500">Accidental retry (new key → 409)</span>
                    <span className="font-mono text-xl line-through text-slate-500 tabular">₹4,000</span>
                  </div>
                </div>
              </div>
            </div>

            {/* ACT 04 — Scoped dispute & clean close */}
            <div className={`relative transition-all duration-700 ${ratio >= 0.70 ? 'translate-y-0 opacity-100' : 'translate-y-8 opacity-30'}`}>
              <span
                aria-hidden="true"
                className={`absolute -left-[34px] top-3 h-3 w-3 rounded-full border-2 border-[#eceee9] transition-colors sm:-left-[54px] sm:h-3.5 sm:w-3.5 ${
                  activeIdx >= 3 ? 'bg-[#0a684e]' : 'bg-slate-300'
                }`}
              />
              <div className="grid grid-cols-1 items-center gap-10 lg:grid-cols-12">
                <div className="space-y-4 lg:col-span-6">
                  <div className="font-mono text-[11px] uppercase tracking-[0.22em] text-[#0a684e]">04 · Resolve</div>
                  <h3 className="font-display text-4xl leading-[1.06] sm:text-5xl">
                    Freeze only what <em className="italic">broke.</em>
                  </h3>
                  <p className="max-w-sm text-base leading-relaxed text-slate-600">
                    Batch 3 arrives short. Only its ₹3,000 freezes into the DELIVERY queue — Admin refunds the client with a recorded reason and closes the ledger.
                  </p>
                </div>
                <div className="lg:col-span-6">
                  <div className="divide-y divide-slate-900/10 border-y border-slate-900/10 font-mono text-xs">
                    <div className="flex items-center justify-between py-4">
                      <span className="text-slate-500">M3 Dispute</span>
                      <span className="font-semibold text-red-700">MISSING_ITEMS → Frozen</span>
                    </div>
                    <div className="flex items-center justify-between py-4">
                      <span className="text-slate-500">Triage queue</span>
                      <span className="font-semibold text-amber-800">DELIVERY</span>
                    </div>
                    <div className="flex items-center justify-between py-4">
                      <span className="text-slate-500">Admin ruling</span>
                      <span className="font-semibold text-[#0a684e]">REFUND ₹3,000 → Client · CLOSED</span>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
