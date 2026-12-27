'use client';

import { useEffect, useRef, useState } from 'react';

/**
 * Tracks normalized scroll progress [0, 1] across a tall sticky storytelling section.
 * Passive scroll listener + requestAnimationFrame for 60fps updates.
 */
export function useScrollProgress() {
  const ref = useRef<HTMLDivElement | null>(null);
  const [progress, setProgress] = useState(0);

  useEffect(() => {
    let rafId: number | null = null;

    const compute = () => {
      rafId = null;
      const el = ref.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const scrollable = Math.max(1, el.offsetHeight - window.innerHeight);
      const raw = -rect.top / scrollable;
      setProgress(Math.max(0, Math.min(1, raw)));
    };

    const schedule = () => {
      if (rafId === null) {
        rafId = window.requestAnimationFrame(compute);
      }
    };

    schedule();
    window.addEventListener('scroll', schedule, { passive: true });
    window.addEventListener('resize', schedule, { passive: true });
    return () => {
      if (rafId !== null) window.cancelAnimationFrame(rafId);
      window.removeEventListener('scroll', schedule);
      window.removeEventListener('resize', schedule);
    };
  }, []);

  return { ref, progress };
}

/**
 * Tracks viewport scroll offset for subtle hero parallax and whether the sticky
 * header is currently passing over a dark narrative chapter.
 */
export function useHeroParallax() {
  const [state, setState] = useState({ scrollY: 0, overDark: false });

  useEffect(() => {
    let rafId: number | null = null;
    const update = () => {
      rafId = null;
      const y = Math.min(1200, Math.max(0, window.scrollY));
      const darkIds = ['problem', 'epilogue'];
      const overDark = darkIds.some((id) => {
        const el = document.getElementById(id);
        if (!el) return false;
        const r = el.getBoundingClientRect();
        return r.top <= 72 && r.bottom >= 72;
      });
      setState((prev) =>
        prev.scrollY === y && prev.overDark === overDark ? prev : { scrollY: y, overDark },
      );
    };
    const schedule = () => {
      if (rafId === null) {
        rafId = window.requestAnimationFrame(update);
      }
    };
    schedule();
    window.addEventListener('scroll', schedule, { passive: true });
    window.addEventListener('resize', schedule, { passive: true });
    return () => {
      if (rafId !== null) window.cancelAnimationFrame(rafId);
      window.removeEventListener('scroll', schedule);
      window.removeEventListener('resize', schedule);
    };
  }, []);

  return state;
}

/**
 * Tracks scroll visibility for borderless editorial story chapters.
 */
export function useSectionProgress() {
  const ref = useRef<HTMLDivElement | null>(null);
  const [ratio, setRatio] = useState(0);

  useEffect(() => {
    let rafId: number | null = null;
    const compute = () => {
      rafId = null;
      const el = ref.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const total = el.offsetHeight + window.innerHeight * 0.3;
      const raw = (window.innerHeight * 0.85 - rect.top) / Math.max(1, total);
      setRatio(Math.max(0, Math.min(1, raw)));
    };
    const schedule = () => {
      if (rafId === null) rafId = window.requestAnimationFrame(compute);
    };
    schedule();
    window.addEventListener('scroll', schedule, { passive: true });
    window.addEventListener('resize', schedule, { passive: true });
    return () => {
      if (rafId !== null) window.cancelAnimationFrame(rafId);
      window.removeEventListener('scroll', schedule);
      window.removeEventListener('resize', schedule);
    };
  }, []);

  return { ref, ratio };
}
