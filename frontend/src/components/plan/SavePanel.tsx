'use client';

import { Heart, Lock, Save } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { FieldError } from '@/components/ui/field';

interface SavePanelProps {
  saving: boolean;
  saveError: string | null;
  hasWorkspace: boolean;
  onSave: (scope: 'personal' | 'shared') => void;
  /** 시트 안에서는 시트 제목이 질문을 대신하므로 제목을 숨긴다. */
  hideTitle?: boolean;
}

/** 저장 위치 선택. 데스크톱 오른쪽 레일과 모바일 선택 시트가 같은 내용을 쓴다. */
export function SavePanel({ saving, saveError, hasWorkspace, onSave, hideTitle }: SavePanelProps) {
  return (
    <div className="grid gap-3">
      <div>
        {hideTitle ? null : <p className="text-[1rem] font-extrabold">이 일정을 어디에 저장할까요?</p>}
        <p className="text-caption text-fg-muted">저장하기 전까지는 보관함이나 커플 플랜에 추가되지 않습니다.</p>
      </div>
      <div className="flex flex-col gap-2">
        <Button type="button" variant="ghost" loading={saving} disabled={saving} onClick={() => onSave('personal')}>
          <Save aria-hidden="true" className="size-4" />
          개인 플랜에 저장
        </Button>
        <Button type="button" loading={saving} disabled={saving || !hasWorkspace} onClick={() => onSave('shared')}>
          {hasWorkspace ? <Heart aria-hidden="true" className="size-4" /> : <Lock aria-hidden="true" className="size-4" />}
          커플 플랜에 저장
        </Button>
      </div>
      {!hasWorkspace && <p className="text-caption text-fg-muted">커플 플랜 저장은 구독 후 사용할 수 있습니다.</p>}
      {saveError && <FieldError>{saveError}</FieldError>}
    </div>
  );
}
