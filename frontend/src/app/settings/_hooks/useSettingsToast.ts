'use client';

import { useCallback, useState } from 'react';

export type ToastType = 'success' | 'error';
export type ShowToast = (message: string, type?: ToastType) => void;

export function useSettingsToast() {
  const [toast, setToast] = useState<{ message: string; type: ToastType } | null>(null);
  const showToast = useCallback<ShowToast>((message, type = 'success') => setToast({ message, type }), []);
  const clearToast = useCallback(() => setToast(null), []);
  return { toast, showToast, clearToast };
}
