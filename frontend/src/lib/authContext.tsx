'use client';

import React, { createContext, useCallback, useContext, useState, useSyncExternalStore } from 'react';
import type { Session } from './types';
import {
  clearPendingRefsForActor,
  listPendingRefsForActor,
  removePendingRef,
  savePendingRef,
  type PendingOperationRef,
} from './pendingStore';

function subscribeOnlineStatus(callback: () => void): () => void {
  window.addEventListener('online', callback);
  window.addEventListener('offline', callback);
  return () => {
    window.removeEventListener('online', callback);
    window.removeEventListener('offline', callback);
  };
}

interface ReplayableMemoryIntent {
  operationId: string;
  label: string;
  replay: () => Promise<unknown>;
}

interface AuthContextValue {
  session: Session | null;
  email: string | null;
  online: boolean;
  pendingRefs: PendingOperationRef[];
  setSession: (session: Session, email: string) => void;
  signOut: () => Promise<void>;
  trackPending: (ref: Omit<PendingOperationRef, 'actorId' | 'createdAt'>, replayIntent?: ReplayableMemoryIntent) => Promise<void>;
  resolvePending: (operationId: string) => Promise<void>;
  getReplayIntent: (operationId: string) => ReplayableMemoryIntent | undefined;
}

const AuthContext = createContext<AuthContextValue | null>(null);

/**
 * Holds JWT bearer tokens STRICTLY in React memory (never localStorage/sessionStorage/cookies)
 * per SECURITY.md. Requires re-login after full browser refresh.
 * Non-secret pending operation references are persisted in actor-partitioned IndexedDB (P1).
 */
export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSessionState] = useState<Session | null>(null);
  const [email, setEmail] = useState<string | null>(null);
  const online = useSyncExternalStore(subscribeOnlineStatus, () => navigator.onLine, () => true);
  const [pendingRefs, setPendingRefs] = useState<PendingOperationRef[]>([]);
  const [memoryIntents] = useState<Map<string, ReplayableMemoryIntent>>(() => new Map());

  const setSession = useCallback((nextSession: Session, userEmail: string) => {
    memoryIntents.clear();
    setSessionState(nextSession);
    setEmail(userEmail.trim().toLowerCase());
    void listPendingRefsForActor(nextSession.userId)
      .then(setPendingRefs)
      .catch(() => setPendingRefs([]));
  }, [memoryIntents]);

  const signOut = useCallback(async () => {
    const actorId = session?.userId;
    memoryIntents.clear();
    setSessionState(null);
    setEmail(null);
    setPendingRefs([]);
    if (actorId) {
      await clearPendingRefsForActor(actorId).catch(() => {});
    }
  }, [session, memoryIntents]);

  const trackPending = useCallback(
    async (
      ref: Omit<PendingOperationRef, 'actorId' | 'createdAt'>,
      replayIntent?: ReplayableMemoryIntent
    ) => {
      if (!session) return;
      const full: PendingOperationRef = {
        ...ref,
        actorId: session.userId,
        createdAt: new Date().toISOString(),
      };
      if (replayIntent) {
        memoryIntents.set(full.operationId, replayIntent);
      }
      setPendingRefs((prev) => [full, ...prev.filter((p) => p.operationId !== full.operationId)]);
      await savePendingRef(full).catch(() => {});
    },
    [session, memoryIntents]
  );

  const resolvePending = useCallback(
    async (operationId: string) => {
      memoryIntents.delete(operationId);
      setPendingRefs((prev) => prev.filter((p) => p.operationId !== operationId));
      if (session) {
        await removePendingRef(session.userId, operationId).catch(() => {});
      }
    },
    [session, memoryIntents]
  );

  const getReplayIntent = useCallback(
    (operationId: string) => memoryIntents.get(operationId),
    [memoryIntents]
  );

  return (
    <AuthContext.Provider
      value={{
        session,
        email,
        online,
        pendingRefs,
        setSession,
        signOut,
        trackPending,
        resolvePending,
        getReplayIntent,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
