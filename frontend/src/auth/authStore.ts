import { create } from 'zustand';
import { createJSONStorage, persist } from 'zustand/middleware';
import type { LoginResponse, Role } from '../api/types';
import { queryClient } from '../api/queryClient';

interface Session {
  token: string;
  role: Role;
  email: string;
  expiresAt: number;
}
interface AuthState {
  session: Session | null;
  expired: boolean;
  signIn: (response: LoginResponse, email: string) => void;
  signOut: (expired?: boolean) => void;
}

// sessionStorage keeps a login across refreshes in this browser tab.
export const useAuth = create<AuthState>()(persist((set) => ({
  session: null,
  expired: false,
  signIn: (response, email) => {
    queryClient.clear();
    set({ expired: false, session: {
      token: response.accessToken, role: response.role, email: email.trim().toLowerCase(),
      expiresAt: Date.now() + response.expiresIn * 1000,
    } });
  },
  signOut: (expired = false) => {
    set({ session: null, expired });
    queryClient.clear();
  },
}), {
  name: 'stockpilot-session',
  storage: createJSONStorage(() => sessionStorage),
  partialize: ({ session }) => ({ session }),
}));
