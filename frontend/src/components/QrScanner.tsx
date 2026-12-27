'use client';

import React, { useEffect, useId, useRef, useState } from 'react';
import { Camera, CameraOff } from 'lucide-react';
import { PROOF_TOKEN_REGEX } from '@/lib/types';

interface QrScannerProps {
  onTokenDetected: (token: string) => void;
}

/**
 * Optional client-side camera QR scanner loaded dynamically ONLY after explicit user click.
 * Strictly validates 43-char base64url token format and NEVER navigates to scanned URLs.
 * Stops media tracks immediately on scan, close, or unmount.
 */
export function QrScanner({ onTokenDetected }: QrScannerProps) {
  const regionId = useId().replace(/:/g, '');
  const [active, setActive] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const scannerRef = useRef<{ stop: () => Promise<void>; clear: () => void } | null>(null);

  const stopScanner = async () => {
    const inst = scannerRef.current;
    scannerRef.current = null;
    if (inst) {
      try {
        await inst.stop();
      } catch {
        // Already stopped
      }
      try {
        inst.clear();
      } catch {
        // Already cleared
      }
    }
    setActive(false);
  };

  useEffect(() => {
    return () => {
      void stopScanner();
    };
  }, []);

  const startScanner = async () => {
    setError(null);
    setActive(true);
    try {
      const mod = await import('html5-qrcode');
      const instance = new mod.Html5Qrcode(regionId);
      scannerRef.current = instance;
      await instance.start(
        { facingMode: 'environment' },
        { fps: 8, qrbox: { width: 220, height: 220 } },
        (decodedText) => {
          const trimmed = decodedText.trim();
          if (!PROOF_TOKEN_REGEX.test(trimmed)) {
            setError('Scanned code is not a valid 43-character SplitGrid proof token. Ignored safely.');
            return;
          }
          onTokenDetected(trimmed);
          void stopScanner();
        },
        () => {
          // Ignore per-frame decode misses
        }
      );
    } catch {
      setError('Camera unavailable or permission denied. Use the paste fallback field below.');
      await stopScanner();
    }
  };

  return (
    <div className="space-y-2">
      <div className="flex items-center gap-2">
        {!active ? (
          <button type="button" onClick={startScanner} className="btn-secondary text-xs">
            <Camera className="h-3.5 w-3.5" />
            Scan QR with camera
          </button>
        ) : (
          <button type="button" onClick={stopScanner} className="btn-secondary text-xs">
            <CameraOff className="h-3.5 w-3.5" />
            Stop camera
          </button>
        )}
        <span className="text-xs text-slate-500">Camera access starts only when requested.</span>
      </div>
      {active && <div id={regionId} className="max-w-xs overflow-hidden rounded-lg border bg-black/5" />}
      {error && (
        <p role="alert" className="text-xs font-medium text-red-700">
          {error}
        </p>
      )}
    </div>
  );
}
