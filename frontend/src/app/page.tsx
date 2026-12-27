'use client';

import React from 'react';
import { useAuth } from '@/lib/authContext';
import { LoginView } from '@/components/LoginView';
import { PartyDashboard } from '@/components/PartyDashboard';
import { AdminDisputesView } from '@/components/AdminDisputesView';

export default function HomePage() {
  const { session } = useAuth();
  if (!session) return <LoginView />;
  if (session.role === 'ADMIN') return <AdminDisputesView />;
  return <PartyDashboard />;
}
