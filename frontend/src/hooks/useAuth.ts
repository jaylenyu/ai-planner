'use client';

import { useState } from 'react';
import { authApi, ApiError } from '../lib/api';
import { event } from '../lib/ga4';
import {
  useAuthStore,
  selectIsLoggedIn,
  selectHydrated,
} from '../stores/authStore';

export function useAuth() {
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [errorStatus, setErrorStatus] = useState<number | null>(null);
  const isLoggedIn = useAuthStore(selectIsLoggedIn);
  const hydrated = useAuthStore(selectHydrated);

  const login = async (email: string, password: string) => {
    setLoading(true);
    setError(null);
    setErrorStatus(null);
    try {
      const res = await authApi.login(email, password);
      useAuthStore.getState().setTokens(res.access_token, res.refresh_token);
      event('login', { method: 'email' });
      return true;
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        setErrorStatus(err.status);
      } else {
        setError('로그인 실패');
      }
      return false;
    } finally {
      setLoading(false);
    }
  };

  // 로컬 토큰을 먼저 지우고 서버 폐기 요청은 기다리지 않는다 (화면 전환이 서버 응답에 묶이지 않도록)
  const logout = async () => {
    const refreshToken = useAuthStore.getState().refreshToken;
    useAuthStore.getState().clearTokens();
    if (refreshToken) {
      void authApi.logout(refreshToken).catch(() => {
        // 서버 폐기 실패는 무시 (토큰은 만료 시 정리됨)
      });
    }
  };

  return { login, logout, loading, error, errorStatus, isLoggedIn, hydrated };
}
