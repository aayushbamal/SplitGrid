'use client';

import React, { useEffect, useRef, useState } from 'react';
import QRCode from 'qrcode';
import { Copy, Check, RefreshCw } from 'lucide-react';
import { SplitGridLogo } from './SplitGridLogo';

interface QrDisplayProps {
  token: string;
  expiresAt: string;
  milestonePosition: number;
  onRotate: () => void;
  rotating: boolean;
}

/**
 * Renders the single-use 43-char base64url delivery proof locally to canvas.
 * Never transmits tokens to any external QR service or persistent storage.
 */
export function QrDisplay({ token, expiresAt, milestonePosition, onRotate, rotating }: QrDisplayProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [secondsLeft, setSecondsLeft] = useState<number>(120);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (canvasRef.current) {
      void QRCode.toCanvas(canvasRef.current, token, {
        width: 210,
        margin: 2,
        errorCorrectionLevel: 'M',
        color: { dark: '#0f172a', light: '#ffffff' },
      });
    }
  }, [token]);

  useEffect(() => {
    const update = () => {
      const ms = Date.parse(expiresAt) - Date.now();
      setSecondsLeft(Math.max(0, Math.ceil(ms / 1000)));
    };
    update();
    const id = window.setInterval(update, 500);
    return () => window.clearInterval(id);
  }, [expiresAt]);

  const expired = secondsLeft === 0;

  const copyToken = async () => {
    try {
      await navigator.clipboard.writeText(token);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard may be unavailable; user can select token text manually.
    }
  };

  return (
    <div className="mt-3 rounded-xl border border-slate-200 bg-slate-50 p-4">
      <div className="flex flex-col items-start gap-4 sm:flex-row sm:items-center">
        <div className={`rounded-lg border bg-white p-2 ${expired ? 'opacity-40 grayscale' : ''}`}>
          <canvas ref={canvasRef} aria-label={`Delivery proof QR code for milestone M${milestonePosition}`} />
        </div>
        <div className="min-w-0 flex-1 space-y-2.5">
          <div className="flex flex-wrap items-center gap-2">
            <span className="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-slate-600">
              <SplitGridLogo className="h-4 w-4 shrink-0" tone="dark" />
              Single-Use Proof · M{milestonePosition}
            </span>
            <span
              className={`rounded-full px-2 py-0.5 text-xs font-semibold tabular ${
                expired ? 'bg-red-100 text-red-800' : secondsLeft <= 20 ? 'bg-amber-100 text-amber-800' : 'bg-emerald-100 text-emerald-800'
              }`}
            >
              {expired ? 'Expired — rotate required' : `Expires in ${secondsLeft}s`}
            </span>
          </div>
          <p className="text-xs text-slate-600">
            Held in memory only. Show this QR or share the fallback code directly with the client. Hide screen recording during handoff.
          </p>
          <div className="flex items-center gap-2 rounded-lg border bg-white px-3 py-2">
            <code className="min-w-0 flex-1 truncate font-mono text-xs text-slate-800" aria-label="Proof token">
              {token}
            </code>
            <button type="button" onClick={copyToken} className="btn-secondary !px-2.5 !py-1 text-xs">
              {copied ? <Check className="h-3.5 w-3.5 text-emerald-700" /> : <Copy className="h-3.5 w-3.5" />}
              {copied ? 'Copied' : 'Copy'}
            </button>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" onClick={onRotate} disabled={rotating} className="btn-secondary text-xs">
              <RefreshCw className={`h-3.5 w-3.5 ${rotating ? 'animate-spin' : ''}`} />
              {rotating ? 'Rotating…' : 'Rotate proof code'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
