'use client';

import React, { useRef, useState } from 'react';
import { ArrowDown, ArrowRight, ArrowUp, Lock } from 'lucide-react';
import { splitGridApi, ApiClientError } from '@/lib/apiClient';
import { useAuth } from '@/lib/authContext';
import { DEMO_ACCOUNTS } from '@/lib/types';
import { ProblemTheater } from './landing/ProblemTheater';
import { SolutionTheater } from './landing/SolutionTheater';
import { useHeroParallax } from './landing/useScrollProgress';

export function LoginView() {
  const { setSession } = useAuth();
  const passwordInputRef = useRef<HTMLInputElement | null>(null);
  const { scrollY, overDark } = useHeroParallax();

  const [email, setEmail] = useState('client@example.test');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const jumpToSignIn = () => {
    const el = document.getElementById('signin');
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
    window.setTimeout(() => passwordInputRef.current?.focus(), 460);
  };

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!email.trim() || !password) {
      setError('Enter your email and local lab password.');
      return;
    }
    setBusy(true);
    try {
      const res = await splitGridApi.login(email, password);
      setSession(res.data, email);
    } catch (err) {
      if (err instanceof ApiClientError) {
        setError(`${err.message} (${err.code})`);
      } else {
        setError('Unable to reach the authentication service.');
      }
    } finally {
      setBusy(false);
    }
  };

  const navScrolled = scrollY > 40;

  return (
    <div className="overflow-x-clip bg-[#dcddd8] text-slate-900">
      {/* Ultra-minimal floating glass navigation (exact 64px height to pair with hero offset) */}
      <header
        className={`sticky top-0 z-30 h-16 transition-colors duration-300 ${
          overDark
            ? 'border-b border-white/10 bg-[#060a0e]/78 text-white backdrop-blur-xl'
            : navScrolled
              ? 'border-b border-slate-900/8 bg-[#e6e7e2]/84 text-slate-900 backdrop-blur-xl'
              : 'border-b border-transparent bg-transparent text-slate-900'
        }`}
      >
        <div className="mx-auto flex h-full max-w-7xl items-center justify-between px-6 sm:px-10">
          <a href="#top" className="flex items-center gap-2.5">
            <span className="flex h-7 w-7 items-center justify-center rounded-lg bg-[#0a684e] text-[11px] font-bold text-white">
              SG
            </span>
            <span className={`text-sm font-semibold tracking-tight ${overDark ? 'text-white' : 'text-slate-900'}`}>
              SplitGrid
            </span>
          </a>
          <nav
            aria-label="Story chapters"
            className={`hidden items-center gap-8 text-xs font-medium md:flex ${overDark ? 'text-slate-300' : 'text-slate-700'}`}
          >
            <a href="#problem" className={`transition-colors ${overDark ? 'hover:text-white' : 'hover:text-slate-950'}`}>
              The problem
            </a>
            <a href="#how-it-works" className={`transition-colors ${overDark ? 'hover:text-white' : 'hover:text-slate-950'}`}>
              How we solved it
            </a>
            <a href="#proof" className={`transition-colors ${overDark ? 'hover:text-white' : 'hover:text-slate-950'}`}>
              Live proof
            </a>
          </nav>
          <button
            type="button"
            onClick={jumpToSignIn}
            className={`rounded-full px-4 py-1.5 text-xs font-semibold transition-colors cursor-pointer ${
              overDark
                ? 'bg-white text-slate-950 hover:bg-emerald-200'
                : 'bg-slate-900 text-white hover:bg-[#0a684e]'
            }`}
          >
            Sign in
          </button>
        </div>
      </header>

      {/* ACT 00 — FULL-BLEED SEAMLESS HERO (sculpture sits in open space below copy, zero overlap, zero box) */}
      <section
        id="top"
        className="relative -mt-16 flex min-h-[calc(100svh-29px)] items-center overflow-x-clip px-6 pb-10 pt-24 sm:px-10 lg:px-14"
        style={{
          background:
            'radial-gradient(ellipse 88% 82% at 38% 60%, #eeefe9 0%, #e5e6e0 48%, #dcddd8 100%)',
        }}
      >
        {/* Soft bottom melt so scroll slides seamlessly into obsidian Chapter 01 */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-x-0 bottom-0 h-20 bg-gradient-to-b from-transparent to-[#dcddd8]"
        />

        {/* Hero Foreground: Clean Editorial Typography + Seamless Sculpture on Left, Airy Frosted Sign-In on Right */}
        <div className="relative z-10 mx-auto grid w-full max-w-7xl grid-cols-1 items-center gap-10 lg:grid-cols-12 lg:gap-12">
          <div className="flex flex-col justify-between lg:col-span-7">
            <div className="space-y-4">
              <div className="font-mono text-[10px] uppercase tracking-[0.26em] text-[#0a684e]">
                Double-entry · Serializable · RF 3 YugabyteDB
              </div>
              <h1 className="font-display text-5xl leading-[0.98] tracking-tight text-slate-950 sm:text-6xl lg:text-[74px]">
                Money moves <em className="italic text-[#0a684e]">once.</em>
                <br />
                Even when networks fail.
              </h1>
              <p className="max-w-lg text-[15px] leading-relaxed text-slate-700 sm:text-base">
                Milestone escrow built to reserve upfront, verify delivery, and survive mid-flight crashes without double charges.
              </p>
            </div>

            {/* Seamless 4-edge feathered sculpture in open space below the copy — zero text collision */}
            <div
              className="pointer-events-none relative mt-5 h-[190px] w-full overflow-hidden sm:h-[240px] lg:mt-6 lg:h-[275px] lg:max-w-[680px]"
              style={{
                transform: `translate3d(0, ${Math.round(scrollY * 0.08)}px, 0)`,
              }}
            >
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src="/images/hero-escrow.jpg"
                alt="Three interlocking emerald and frosted-glass blocks representing milestone escrow"
                className="mask-feather-hero h-full w-full object-cover object-[50%_54%] brightness-[1.03] contrast-[1.03]"
              />
            </div>

            <div className="mt-4 flex flex-wrap items-center justify-between gap-4 border-t border-slate-900/10 pt-4 lg:max-w-[680px]">
              <a
                href="#problem"
                className="inline-flex items-center gap-2.5 font-mono text-[11px] font-semibold uppercase tracking-[0.2em] text-slate-700 transition-colors hover:text-[#0a684e]"
              >
                <span>Scroll the story</span>
                <ArrowDown className="animate-float-cue h-3.5 w-3.5" />
              </a>
              <div className="flex items-center gap-5 font-mono text-[11px] text-slate-600 tabular">
                <span>₹20,000 conserved</span>
                <span className="h-3 w-px bg-slate-900/20" aria-hidden="true" />
                <span>120s proof TTL</span>
              </div>
            </div>
          </div>

          {/* Embedded Sign-In — quiet frosted glass resting lightly over the open studio space */}
          <div id="signin" className="scroll-mt-24 lg:col-span-5">
            <div className="glass-signin mx-auto max-w-md p-6 sm:p-8">
              <div className="flex items-center gap-2 text-slate-900">
                <Lock className="h-4 w-4 text-[#0a684e]" />
                <h2 className="text-lg font-semibold tracking-tight">Sign in to lab workspace</h2>
              </div>
              <p className="mt-1 text-xs leading-relaxed text-slate-600">
                Select a seeded identity and enter the local password from <code className="font-mono text-slate-800">infrastructure/.env</code>.
              </p>

              <div className="mt-5 grid grid-cols-1 gap-2 sm:grid-cols-2" role="group" aria-label="Seeded demo identities">
                {DEMO_ACCOUNTS.map((acct) => {
                  const selected = email.trim().toLowerCase() === acct.email;
                  return (
                    <button
                      key={acct.email}
                      type="button"
                      onClick={() => {
                        setEmail(acct.email);
                        setError(null);
                      }}
                      className={`rounded-xl border px-3 py-2 text-left text-xs transition-all cursor-pointer ${
                        selected
                          ? 'border-[#0a684e] bg-[#e6f4ef]/90 text-[#0a684e]'
                          : 'border-slate-900/10 bg-white/55 text-slate-700 hover:bg-white/90'
                      }`}
                    >
                      <div className="font-semibold leading-snug">{acct.label}</div>
                      <div className="mt-0.5 truncate font-mono text-[10px] opacity-75">{acct.email}</div>
                    </button>
                  );
                })}
              </div>

              <form onSubmit={onSubmit} className="mt-5 space-y-4">
                <div>
                  <label htmlFor="login-email" className="mb-1.5 block text-xs font-semibold text-slate-800">
                    Email address
                  </label>
                  <input
                    id="login-email"
                    type="email"
                    autoComplete="username"
                    className="input-field"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    required
                  />
                </div>
                <div>
                  <label htmlFor="login-password" className="mb-1.5 block text-xs font-semibold text-slate-800">
                    Password
                  </label>
                  <input
                    ref={passwordInputRef}
                    id="login-password"
                    type="password"
                    autoComplete="current-password"
                    className="input-field"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    required
                  />
                </div>

                {error && (
                  <div role="alert" className="rounded-xl border border-red-200 bg-red-50/90 px-3 py-2 text-xs font-medium text-red-800">
                    {error}
                  </div>
                )}

                <button type="submit" disabled={busy} className="btn-primary w-full py-2.5">
                  {busy ? 'Authenticating…' : 'Sign in'}
                  <ArrowRight className="h-4 w-4" />
                </button>
              </form>

              <p className="mt-4 text-center text-[11px] text-slate-500">
                Memory-only JWT · 15-min TTL · Re-login after refresh
              </p>
            </div>
          </div>
        </div>
      </section>

      {/* CHAPTER 01 — Seamless Obsidian Story Theater (The Problem) */}
      <ProblemTheater />

      {/* CHAPTER 02 — Continuous Vertical Emerald Spine (How We Solved It) */}
      <SolutionTheater />

      {/* CHAPTER 03 — Full-Bleed Studio Spread (Live Verified Proof) */}
      <section
        id="proof"
        className="relative overflow-hidden px-6 pb-40 pt-28 text-slate-900 sm:px-10 lg:px-16"
        style={{
          background:
            'radial-gradient(ellipse 85% 90% at 32% 52%, #f1f1ee 0%, #eaeae5 48%, #e4e5df 100%)',
        }}
      >
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-x-0 top-0 h-24 bg-gradient-to-b from-[#eceee9] to-transparent"
        />

        <div className="relative mx-auto grid max-w-6xl grid-cols-1 items-center gap-12 lg:grid-cols-12">
          {/* Seamless 4-edge feathered monolith sculpture — zero border, zero box */}
          <div className="lg:col-span-6">
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img
              src="/images/consensus-vault.jpg"
              alt="Three forest-emerald monolith pillars encircled by precision rings representing RF 3 distributed consensus"
              className="mask-feather-vault mx-auto aspect-[4/3] w-full max-w-[580px] object-cover object-center brightness-[1.03] contrast-[1.03]"
            />
          </div>

          <div className="space-y-8 lg:col-span-6">
            <div className="space-y-4">
              <div className="font-mono text-[10px] uppercase tracking-[0.26em] text-[#0a684e]">
                Chapter 03 — Tested on live failure
              </div>
              <h2 className="font-display text-5xl leading-[1.03] tracking-tight text-slate-950 sm:text-6xl">
                We killed a live node. <em className="italic text-[#0a684e]">The ledger held.</em>
              </h2>
              <p className="max-w-md text-base leading-relaxed text-slate-600">
                Replicated across three local YugabyteDB zones. Every number below comes from this lab run.
              </p>
            </div>

            <div className="divide-y divide-slate-900/12 border-y border-slate-900/12">
              <div className="flex items-baseline justify-between gap-4 py-4">
                <span className="font-display text-3xl text-slate-950 tabular">RF 3</span>
                <span className="font-mono text-xs text-slate-600">Identical reads on yb1 · yb2 · yb3</span>
              </div>
              <div className="flex items-baseline justify-between gap-4 py-4">
                <span className="font-display text-3xl text-slate-950 tabular">10× race</span>
                <span className="font-mono text-xs text-slate-600">1 unique payout · 10 replays</span>
              </div>
              <div className="flex items-baseline justify-between gap-4 py-4">
                <span className="font-display text-3xl text-slate-950 tabular">Q1 – Q6</span>
                <span className="font-mono text-xs text-slate-600">0 violations after SIGKILL</span>
              </div>
              <div className="flex items-baseline justify-between gap-4 py-4">
                <span className="font-display text-3xl text-slate-950 tabular">Paise</span>
                <span className="font-mono text-xs text-slate-600">Checked integer math · 0 floats</span>
              </div>
            </div>
          </div>
        </div>

        {/* Silky gradient melt straight into deep-emerald Epilogue */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-x-0 bottom-0 h-32 bg-gradient-to-b from-transparent via-[#345c4f]/45 to-[#08382b]"
        />
      </section>

      {/* CHAPTER 04 — Tranquil Deep-Emerald Epilogue */}
      <footer id="epilogue" className="relative bg-[#08382b] px-6 py-24 text-white sm:px-10 lg:px-16">
        <div className="mx-auto flex max-w-6xl flex-col items-start justify-between gap-10 sm:flex-row sm:items-end">
          <div className="space-y-4">
            <div className="font-mono text-[10px] uppercase tracking-[0.26em] text-emerald-200/75">
              Epilogue
            </div>
            <h2 className="max-w-xl font-display text-5xl leading-[1.03] tracking-tight text-white sm:text-6xl">
              Now inspect the live <em className="italic text-emerald-200">ledger</em> yourself.
            </h2>
            <p className="text-xs font-medium tracking-wide text-emerald-100/70">
              Simulated INR · No real funds · Local hackathon prototype
            </p>
          </div>
          <button
            type="button"
            onClick={jumpToSignIn}
            className="inline-flex shrink-0 items-center gap-2 rounded-full bg-white px-6 py-3 text-sm font-semibold text-[#08382b] shadow-lg transition-transform hover:-translate-y-0.5 cursor-pointer"
          >
            Sign in to workspace
            <ArrowUp className="h-4 w-4" />
          </button>
        </div>
      </footer>
    </div>
  );
}
