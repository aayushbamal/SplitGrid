import React from 'react';

interface SplitGridLogoProps {
  className?: string;
  /** Light primary stroke for dark backgrounds; dark slate stroke for light backgrounds. */
  tone?: 'light' | 'dark';
}

export function SplitGridLogo({ className = 'h-7 w-7', tone = 'dark' }: SplitGridLogoProps) {
  const primary = tone === 'light' ? '#F2EFE9' : '#0F172A';
  return (
    <svg viewBox="0 0 120 120" className={className} aria-hidden="true">
      <path
        d="M26 52 V36 A17 17 0 0 1 60 36 V44"
        fill="none"
        stroke={primary}
        strokeWidth="15"
        strokeLinecap="round"
      />
      <line x1="26" y1="75" x2="26" y2="86" stroke="#0F8A66" strokeWidth="15" strokeLinecap="round" />
      <path
        d="M94 68 V84 A17 17 0 0 1 60 84 V76"
        fill="none"
        stroke="#0F8A66"
        strokeWidth="15"
        strokeLinecap="round"
      />
      <line x1="94" y1="68" x2="82" y2="68" stroke="#0F8A66" strokeWidth="15" strokeLinecap="round" />
      <line x1="94" y1="45" x2="94" y2="34" stroke={primary} strokeWidth="15" strokeLinecap="round" />
      <circle cx="60" cy="60" r="7.5" fill="#E6A22E" />
    </svg>
  );
}
