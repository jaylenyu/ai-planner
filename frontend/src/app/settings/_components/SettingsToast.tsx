'use client';

import { useEffect } from 'react';
import { CircleAlert, CircleCheck } from 'lucide-react';
import { cn } from '@/lib/utils';
import type { ToastType } from '../_hooks/useSettingsToast';

/** 4초 뒤 사라지는 알림. 성공은 role="status", 오류는 role="alert". 색 + 아이콘 + 문구. */
export function SettingsToast({ message, type, onClose }: { message: string; type: ToastType; onClose: () => void }) {
  useEffect(() => {
    const t = setTimeout(onClose, 4000);
    return () => clearTimeout(t);
  }, [onClose]);

  const Icon = type === 'success' ? CircleCheck : CircleAlert;
  return (
    <div
      role={type === 'error' ? 'alert' : 'status'}
      className={cn(
        'fixed bottom-24 left-1/2 z-50 flex w-[min(92vw,26rem)] -translate-x-1/2 items-start gap-2.5 rounded-md px-4 py-3 text-body font-bold shadow-pop sm:bottom-8',
        type === 'success' ? 'bg-fg text-bg' : 'bg-danger text-on-danger',
      )}
    >
      <Icon aria-hidden="true" className="mt-0.5 size-5 shrink-0" />
      <span className="min-w-0">{message}</span>
    </div>
  );
}
