'use client';

import React from 'react';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import {
  Activity,
  FilePlus2,
  History,
  LayoutDashboard,
  LogOut,
  RotateCcw,
  Scale,
  ShieldCheck,
  Wifi,
  WifiOff,
} from 'lucide-react';
import { useAuth } from '@/lib/authContext';
import { PendingRecoveryBanner } from './PendingRecoveryBanner';

export function AppShell({ children }: { children: React.ReactNode }) {
  const { session, email, online, signOut } = useAuth();
  const pathname = usePathname();
  const router = useRouter();

  const handleSignOut = async () => {
    await signOut();
    router.push('/');
  };

  const navItems = session
    ? session.role === 'ADMIN'
      ? [
          { href: '/', label: 'Disputes', icon: Scale },
          { href: '/transactions', label: 'Ledger', icon: History },
          { href: '/reliability', label: 'Reliability & Chaos', icon: Activity },
          { href: '/recovery', label: 'Recovery', icon: RotateCcw },
        ]
      : session.role === 'CLIENT'
        ? [
            { href: '/', label: 'Dashboard', icon: LayoutDashboard },
            { href: '/contracts/new', label: 'New Contract', icon: FilePlus2 },
            { href: '/transactions', label: 'Ledger', icon: History },
            { href: '/recovery', label: 'Recovery', icon: RotateCcw },
          ]
        : [
            { href: '/', label: 'Dashboard', icon: LayoutDashboard },
            { href: '/transactions', label: 'Ledger', icon: History },
            { href: '/recovery', label: 'Recovery', icon: RotateCcw },
          ]
    : [];

  return (
    <div className="min-h-screen bg-[var(--color-canvas)]">
      {/* Persistent Simulated INR Compliance Bar */}
      <div className="border-b border-slate-800 bg-slate-900 px-4 py-1.5 text-xs text-slate-200">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <ShieldCheck className="h-3.5 w-3.5 text-emerald-400" />
            <span className="font-semibold tracking-wide text-white">Simulated INR · No real funds</span>
            <span className="hidden text-slate-400 sm:inline">Local hackathon prototype · Isolated ledger only</span>
          </div>
          <div className="flex items-center gap-1.5 font-medium">
            {online ? (
              <>
                <Wifi className="h-3.5 w-3.5 text-emerald-400" />
                <span className="text-emerald-300">Network online</span>
              </>
            ) : (
              <>
                <WifiOff className="h-3.5 w-3.5 text-amber-400" />
                <span className="text-amber-300">Offline — writes paused</span>
              </>
            )}
          </div>
        </div>
      </div>

      {/* Primary Header */}
      {session && (
        <header className="sticky top-0 z-30 border-b bg-white/95 backdrop-blur">
          <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
            <div className="flex items-center gap-6">
              <Link href="/" className="flex items-center gap-2.5 text-slate-900">
                <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-[#0a684e] text-sm font-bold text-white">
                  SG
                </span>
                <div className="leading-tight">
                  <div className="text-sm font-bold tracking-tight">SplitGrid</div>
                  <div className="text-[11px] font-medium text-slate-500">Milestone Escrow</div>
                </div>
              </Link>
              <nav aria-label="Primary navigation" className="flex flex-wrap items-center gap-1">
                {navItems.map((item) => {
                  const active = pathname === item.href || (item.href !== '/' && pathname.startsWith(item.href));
                  const Icon = item.icon;
                  return (
                    <Link
                      key={item.href}
                      href={item.href}
                      className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
                        active
                          ? 'bg-[#e6f4ef] text-[#0a684e]'
                          : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                      }`}
                    >
                      <Icon className="h-4 w-4" />
                      <span>{item.label}</span>
                    </Link>
                  );
                })}
              </nav>
            </div>
            <div className="flex items-center gap-3">
              <div className="text-right leading-tight">
                <div className="text-xs font-semibold text-slate-800">{email}</div>
                <div className="text-[11px] font-medium text-slate-500">{session.role}</div>
              </div>
              <button type="button" onClick={handleSignOut} className="btn-secondary !px-3 !py-1.5 text-xs">
                <LogOut className="h-3.5 w-3.5" />
                Sign out
              </button>
            </div>
          </div>
        </header>
      )}

      <main className={session ? 'mx-auto max-w-7xl px-4 py-6 sm:px-6' : pathname === '/' ? '' : 'mx-auto max-w-xl px-4 py-16 sm:px-6'}>
        {session && <PendingRecoveryBanner />}
        {children}
      </main>
    </div>
  );
}
