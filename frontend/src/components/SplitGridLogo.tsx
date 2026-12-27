import React from 'react';

interface SplitGridLogoProps {
  className?: string;
  /** Use "light" on dark backgrounds (ivory hook) and "dark" on light backgrounds (slate hook). */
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

interface SplitGridWordmarkProps {
  tone?: 'light' | 'dark';
  size?: 'sm' | 'md' | 'lg';
  subtitle?: string;
  className?: string;
}

/**
 * Paired B2.4 logo mark + signature SplitGrid. lettering matching README lockups.
 */
export function SplitGridWordmark({
  tone = 'dark',
  size = 'sm',
  subtitle,
  className = '',
}: SplitGridWordmarkProps) {
  const iconClass = size === 'lg' ? 'h-9 w-9' : size === 'md' ? 'h-8 w-8' : 'h-7 w-7';
  const textClass =
    size === 'lg'
      ? 'text-xl font-extrabold tracking-tight'
      : size === 'md'
        ? 'text-[15px] font-extrabold tracking-tight'
        : 'text-sm font-extrabold tracking-tight';
  const splitColor = tone === 'light' ? 'text-[#F2EFE9]' : 'text-slate-900';
  const gridColor = tone === 'light' ? 'text-[#10B981]' : 'text-[#0A684E]';
  const subColor = tone === 'light' ? 'text-emerald-200/75' : 'text-slate-500';

  return (
    <span className={`inline-flex items-center gap-2.5 ${className}`}>
      <SplitGridLogo className={iconClass} tone={tone} />
      <span className="leading-tight">
        <span className={`block ${textClass}`}>
          <span className={splitColor}>Split</span>
          <span className={gridColor}>Grid</span>
          <span className="text-[#E6A22E]">.</span>
        </span>
        {subtitle && (
          <span className={`block text-[11px] font-medium ${subColor}`}>{subtitle}</span>
        )}
      </span>
    </span>
  );
}
