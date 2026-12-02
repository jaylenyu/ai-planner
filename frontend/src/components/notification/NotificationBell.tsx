'use client';

import { useState } from 'react';
import { Bell } from 'lucide-react';
import { useNotifications } from '@/hooks/useNotifications';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { EmptyState } from '@/components/ui/empty-state';
import { notificationIcon, notificationLabel, notificationSummary } from './meta';

export function NotificationBell() {
  const [open, setOpen] = useState(false);
  const { items, unreadCount, markRead, markAllRead } = useNotifications();

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="relative flex size-11 cursor-pointer items-center justify-center rounded-full text-fg-muted transition-colors hover:bg-surface-2 hover:text-brand-700"
        aria-label={unreadCount > 0 ? `알림, 읽지 않은 ${unreadCount}건` : '알림'}
      >
        <Bell aria-hidden="true" className="size-5" />
        {unreadCount > 0 && (
          <span
            aria-hidden="true"
            className="absolute -top-0.5 -right-0.5 inline-flex min-h-5 min-w-5 items-center justify-center rounded-full bg-brand-600 px-1 text-label font-bold text-on-brand"
          >
            {unreadCount > 9 ? '9+' : unreadCount}
          </span>
        )}
      </button>

      <Dialog
        open={open}
        onOpenChange={setOpen}
        title="알림"
        description="커플 플랜과 일정 변경사항"
      >
        <div data-density="compact" className="grid gap-3">
          <div className="flex items-center justify-between gap-3">
            <p className="text-caption font-bold text-fg-muted">읽지 않은 알림 {unreadCount}건</p>
            {items.length > 0 && (
              <Button type="button" variant="ghost" size="sm" onClick={() => void markAllRead()}>
                모두 읽음
              </Button>
            )}
          </div>
          {items.length === 0 ? (
            <EmptyState
              illustration={null}
              title="새 알림이 없습니다."
              description="새 소식이 생기면 여기에 표시돼요."
              className="py-4"
            />
          ) : (
            <ul className="max-h-[min(60dvh,28rem)] overflow-y-auto overscroll-contain rounded-md border-(length:--bw) border-border">
              {items.map((item) => {
                const Icon = notificationIcon(item.type);
                return (
                  <li key={item.id} className="border-b border-border last:border-b-0">
                    <button
                      type="button"
                      onClick={() => void markRead(item.id)}
                      aria-label={`${notificationLabel(item.type)}, ${notificationSummary(item.payload)}. 눌러서 읽음 처리`}
                      className="flex min-h-11 w-full cursor-pointer items-start gap-3 bg-surface px-3 py-3 text-left transition-colors hover:bg-surface-2"
                    >
                      <span className="grid size-9 shrink-0 place-items-center rounded-full bg-brand-100 text-brand-700">
                        <Icon aria-hidden="true" className="size-4.5" />
                      </span>
                      <span className="min-w-0 flex-1">
                        <span className="flex items-center gap-1.5 text-body font-bold">
                          {notificationLabel(item.type)}
                          <span aria-hidden="true" className="size-1.75 rounded-full bg-brand-600" />
                        </span>
                        <span className="block truncate text-body text-fg-muted">{notificationSummary(item.payload)}</span>
                        <span className="tnum mt-0.5 block text-caption text-fg-muted">
                          {new Date(item.createdAt).toLocaleString('ko-KR')}
                        </span>
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>
      </Dialog>
    </>
  );
}
