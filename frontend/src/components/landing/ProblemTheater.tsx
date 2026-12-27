'use client';

import React from 'react';
import { useScrollProgress } from './useScrollProgress';

/**
 * Chapter 01 — Full-bleed atmospheric obsidian scroll narrative (NO boxy cards, NO slide tabs).
 * Continuously melts through the problem: standoff -> network fracture -> double-charge.
 */
export function ProblemTheater() {
  const { ref, progress } = useScrollProgress();

  // Smooth continuous opacity curves across [0, 1]
  const fadeWindow = (start: number, peakStart: number, peakEnd: number, end: number) => {
    if (progress <= start || progress >= end) return 0;
    if (progress < peakStart) return (progress - start) / Math.max(0.001, peakStart - start);
    if (progress > peakEnd) return (end - progress) / Math.max(0.001, end - peakEnd);
    return 1;
  };

  const op0 = fadeWindow(-0.05, 0.04, 0.19, 0.27); // Opening human story
  const op1 = fadeWindow(0.24, 0.32, 0.45, 0.53);  // Who goes first?
  const op2 = fadeWindow(0.49, 0.57, 0.72, 0.80);  // Network snaps mid-flight (full-bleed problem-drop.jpg)
  const op3 = fadeWindow(0.76, 0.84, 1.05, 1.2);   // One panic click pays twice

  // Ghost separation for beat 3
  const dupSpread = Math.round(Math.max(0, Math.min(1, (progress - 0.78) / 0.18)) * 44);

  return (
    <section
      id="problem"
      ref={ref}
      aria-label="The story of why unguarded payments break"
      className="relative h-[420vh] bg-[#060a0e] text-white"
    >
      {/* Seamless melt from hero warm stone (#D9DBD5) straight into obsidian (#060A0E) */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 top-0 h-56 bg-gradient-to-b from-[#dcddd8] via-[#272c2a]/75 to-[#060a0e]"
      />

      <div className="sticky top-0 flex h-screen w-full items-center justify-center overflow-hidden px-6 sm:px-10">
        {/* Full-bleed edge-feathered obsidian sculpture artwork (zero border, zero box) */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 flex items-center justify-center transition-opacity duration-300"
          style={{ opacity: op2 * 0.92 + op3 * 0.22 }}
        >
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img
            src="/images/problem-drop.jpg"
            alt=""
            className="mask-feather-dark h-full w-full max-w-[1600px] object-cover object-center"
            style={{
              transform: `scale(${1 + op2 * 0.04})`,
              transition: 'transform 200ms ease-out',
            }}
          />
          <div className="absolute inset-0 bg-gradient-to-b from-[#060a0e]/70 via-transparent to-[#060a0e]/85" />
        </div>

        {/* Quiet chapter whisper top-left */}
        <div className="pointer-events-none absolute left-6 top-24 z-10 font-mono text-[10px] uppercase tracking-[0.26em] text-slate-400/80 sm:left-12">
          Chapter 01 — The night a payment vanished
        </div>

        {/* BEAT 0: Opening human premise */}
        <div
          className="absolute inset-0 flex flex-col items-center justify-center px-6 text-center"
          style={{
            opacity: op0,
            transform: `translateY(${(1 - op0) * 28}px)`,
            pointerEvents: op0 > 0.2 ? 'auto' : 'none',
          }}
        >
          <p className="font-mono text-[11px] uppercase tracking-[0.24em] text-emerald-300/80">
            100 crates · 3 deliveries · ₹10,000
          </p>
          <h2 className="mt-6 max-w-3xl font-display text-5xl leading-[1.05] tracking-tight text-white sm:text-6xl lg:text-7xl">
            It starts with a simple <em className="italic text-slate-300">agreement.</em>
          </h2>
          <p className="mt-5 max-w-md text-base leading-relaxed text-slate-400">
            A restaurant orders stock from a supplier. Both sides trust the work — until money enters the line.
          </p>
        </div>

        {/* BEAT 1: Who goes first? (borderless hairline separation) */}
        <div
          className="absolute inset-0 flex flex-col items-center justify-center px-6 text-center"
          style={{
            opacity: op1,
            transform: `translateY(${(1 - op1) * 24}px)`,
            pointerEvents: op1 > 0.2 ? 'auto' : 'none',
          }}
        >
          <h2 className="font-display text-5xl leading-[1.04] tracking-tight text-white sm:text-6xl lg:text-7xl">
            Who moves <em className="italic text-amber-300">first?</em>
          </h2>

          <div className="mt-14 flex w-full max-w-2xl items-center justify-between gap-4 px-2">
            <div className="animate-drift-left text-left">
              <div className="font-display text-2xl text-white sm:text-3xl">Client</div>
              <div className="mt-1 font-mono text-[11px] text-slate-400">Pays first? Might not arrive.</div>
            </div>
            <div className="flex flex-1 items-center justify-center gap-3 px-4">
              <span className="h-px flex-1 bg-gradient-to-r from-white/50 to-transparent" />
              <span className="font-display text-3xl text-amber-300/90">?</span>
              <span className="h-px flex-1 bg-gradient-to-l from-white/50 to-transparent" />
            </div>
            <div className="animate-drift-right text-right">
              <div className="font-display text-2xl text-white sm:text-3xl">Worker</div>
              <div className="mt-1 font-mono text-[11px] text-slate-400">Ships first? Might not be paid.</div>
            </div>
          </div>
        </div>

        {/* BEAT 2: Connection snaps directly over the seamless obsidian monolith sculpture */}
        <div
          className="absolute inset-0 flex flex-col items-center justify-between px-6 pb-16 pt-24 text-center sm:pb-20 sm:pt-28"
          style={{
            opacity: op2,
            transform: `translateY(${(1 - op2) * 20}px)`,
            pointerEvents: op2 > 0.2 ? 'auto' : 'none',
          }}
        >
          <div className="pt-2">
            <p className="font-mono text-[11px] uppercase tracking-[0.26em] text-amber-300/90">
              Batch 02 · ₹4,000 in flight
            </p>
            <h2 className="mt-3 font-display text-5xl leading-[1.03] tracking-tight text-white sm:text-6xl lg:text-7xl">
              Then the network <em className="italic text-amber-300">dropped.</em>
            </h2>
          </div>

          {/* Ambient glow centered on the sculpture's own amber spark (exact 50%/50% geometric center) */}
          <div
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 flex items-center justify-center"
          >
            <span className="animate-soft-pulse h-24 w-24 rounded-full bg-amber-400/20 blur-2xl" />
          </div>

          <div className="pb-2">
            <div className="font-mono text-xs tracking-[0.18em] text-amber-200/90">
              503 UNKNOWN_OUTCOME
            </div>
            <p className="mt-2 max-w-md text-sm text-slate-300">
              The screen froze. Did ₹4,000 leave the sender — or never arrive?
            </p>
          </div>
        </div>

        {/* BEAT 3: The panic retry drains twice */}
        <div
          className="absolute inset-0 flex flex-col items-center justify-center px-6 text-center"
          style={{
            opacity: op3,
            transform: `translateY(${(1 - op3) * 24}px)`,
            pointerEvents: op3 > 0.2 ? 'auto' : 'none',
          }}
        >
          <p className="font-mono text-[11px] uppercase tracking-[0.26em] text-red-300/90">
            Without an idempotency key
          </p>
          <h2 className="mt-4 font-display text-5xl leading-[1.03] tracking-tight text-white sm:text-6xl lg:text-7xl">
            One panic click pays <em className="italic text-red-300">twice.</em>
          </h2>

          <div className="relative mt-12 flex items-center justify-center">
            <div
              className="font-mono text-4xl font-semibold tracking-tight text-white/90 tabular sm:text-5xl"
              style={{ transform: `translateX(-${dupSpread}px)` }}
            >
              −₹4,000
            </div>
            <div
              className="font-mono text-4xl font-semibold tracking-tight text-red-400 tabular sm:text-5xl"
              style={{ transform: `translateX(${dupSpread}px)`, opacity: Math.min(1, dupSpread / 22) }}
            >
              −₹4,000
            </div>
          </div>

          <p className="mt-6 max-w-sm text-sm text-slate-400">
            Two debits for one delivery. That is the flaw we built SplitGrid to erase.
          </p>
        </div>

        {/* Quiet bottom hairline progress indicator */}
        <div className="pointer-events-none absolute inset-x-0 bottom-0 h-[2px] bg-white/[0.06]">
          <div
            className="h-full bg-gradient-to-r from-amber-400/70 via-red-400/70 to-emerald-400"
            style={{ width: `${Math.round(progress * 100)}%` }}
          />
        </div>
      </div>

      {/* Seamless transition out of obsidian (#060A0E) into calm gallery stone (#ECEEE9) */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 bottom-0 h-48 bg-gradient-to-b from-[#060a0e] via-[#18221e]/75 to-[#eceee9]"
      />
    </section>
  );
}
