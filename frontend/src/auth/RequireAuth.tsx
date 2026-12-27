import { useEffect } from 'react';
import { Navigate, Outlet } from 'react-router';
import type { Role } from '../api/types';
import { useAuth } from './authStore';
import { ErrorState } from '../components/shared';

export function RequireAuth({ roles }: { roles?: Role[] }) {
  const session = useAuth((state) => state.session);
  const signOut = useAuth((state) => state.signOut);

  useEffect(() => {
    if (!session) return;
    const timer = window.setTimeout(() => signOut(true), Math.max(0, session.expiresAt - Date.now()));
    return () => window.clearTimeout(timer);
  }, [session, signOut]);

  if (!session || session.expiresAt <= Date.now()) return <Navigate to="/login" replace />;
  if (roles && !roles.includes(session.role)) {
    return <ErrorState error={new Error('Your role does not have access to this page.')} />;
  }
  return <Outlet />;
}
