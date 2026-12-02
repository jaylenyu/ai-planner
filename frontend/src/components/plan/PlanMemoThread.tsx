'use client';

import { useState } from 'react';
import { X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/field';
import type { PlanMemo } from '@/lib/types';

interface PlanMemoThreadProps {
  memos: PlanMemo[];
  currentUserId?: string | null;
  onCreate: (content: string) => Promise<void> | void;
  onDelete: (memoId: string) => Promise<void> | void;
}

export function PlanMemoThread({
  memos,
  currentUserId,
  onCreate,
  onDelete,
}: PlanMemoThreadProps) {
  const [content, setContent] = useState('');
  const [saving, setSaving] = useState(false);

  return (
    <div className="space-y-4">
      <div className="space-y-3">
        {memos.length === 0 ? (
          <div className="rounded-2xl border border-border bg-surface-2 px-4 py-5 text-sm text-fg-muted">
            아직 메모가 없습니다.
          </div>
        ) : (
          memos.map((memo) => (
            <div
              key={memo.id}
              className="rounded-2xl border border-border bg-surface px-4 py-3"
            >
              <div className="flex items-center justify-between gap-3">
                <div>
                  <p className="text-sm font-semibold text-fg">
                    {memo.author.nickname}
                  </p>
                  <p className="mt-0.5 text-xs text-fg-muted">
                    {new Date(memo.createdAt).toLocaleString('ko-KR')}
                  </p>
                </div>
                {memo.author.id === currentUserId && (
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    iconOnly
                    onClick={() => void onDelete(memo.id)}
                    className="border-transparent text-fg-muted hover:bg-danger-bg hover:text-danger"
                    aria-label="메모 삭제"
                  >
                    <X aria-hidden="true" className="size-4" />
                  </Button>
                )}
              </div>
              <p className="mt-2 text-sm leading-6 text-fg">
                {memo.content}
              </p>
            </div>
          ))
        )}
      </div>

      <div className="space-y-2">
        <Textarea
          value={content}
          onChange={(e) => setContent(e.target.value)}
          rows={3}
          aria-label="메모 작성"
          placeholder="메모를 남겨보세요"
        />
        <Button
          type="button"
          size="sm"
          loading={saving}
          disabled={!content.trim()}
          onClick={async () => {
            const next = content.trim();
            if (!next) return;
            setSaving(true);
            try {
              await onCreate(next);
              setContent('');
            } finally {
              setSaving(false);
            }
          }}
        >
          메모 추가
        </Button>
      </div>
    </div>
  );
}
