'use client';

import * as React from 'react';
import { X } from 'lucide-react';

import { cn } from '@/lib/utils';

/**
 * 네이티브 <dialog> + showModal(): 포커스 트랩, 배경 비활성(inert), ESC, aria-modal 을 브라우저가 처리하고,
 * 닫으면 열기 전 포커스로 돌아간다. 여기서는 스크롤 잠금, 제목/설명 연결, 배경 클릭 닫기를 더한다.
 *
 * presentation
 *  - "dialog": 항상 가운데 카드
 *  - "responsive": 640px 미만에서는 바텀시트, 이상은 가운데 카드 (기본)
 *  - "sheet": 항상 하단 시트 (BottomSheet)
 *  - "document": 긴 문서(약관 등). 640px 미만에서는 전체 화면, 이상은 넓은 카드. 본문만 스크롤된다.
 */
export type DialogPresentation = 'dialog' | 'responsive' | 'sheet' | 'document';

export interface DialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: React.ReactNode;
  description?: React.ReactNode;
  presentation?: DialogPresentation;
  /** 닫기(X) 버튼을 숨긴다. 확인 다이얼로그처럼 하단에 취소 버튼이 있을 때. ESC 는 항상 동작한다. */
  hideClose?: boolean;
  className?: string;
  children?: React.ReactNode;
  /** 하단 액션 영역. 시트에서는 세로로 쌓인다. */
  footer?: React.ReactNode;
}

let lockCount = 0;
function lockScroll() {
  if (lockCount++ === 0) document.documentElement.style.overflow = 'hidden';
  return () => {
    if (--lockCount === 0) document.documentElement.style.overflow = '';
  };
}

// Tailwind 는 클래스를 정적으로 찾으므로 변형 접두어를 문자열로 조합하지 말고 전부 풀어 쓴다.
const sheetClasses =
  'mt-auto mb-0 w-full max-w-none rounded-b-none rounded-t-lg pb-[max(var(--pad-card),env(safe-area-inset-bottom))] animate-sheet-in';
const centerClasses = 'm-auto w-full max-w-105 rounded-lg animate-dialog-in';
const responsiveClasses =
  'max-sm:mt-auto max-sm:mb-0 max-sm:w-full max-sm:max-w-none max-sm:rounded-b-none max-sm:rounded-t-lg max-sm:pb-[max(var(--pad-card),env(safe-area-inset-bottom))] max-sm:animate-sheet-in sm:m-auto sm:w-full sm:max-w-105 sm:rounded-lg sm:animate-dialog-in';

const documentClasses =
  'open:flex open:flex-col max-sm:m-0 max-sm:h-dvh max-sm:max-h-none max-sm:w-full max-sm:max-w-none max-sm:rounded-none max-sm:border-0 max-sm:pt-[max(var(--pad-card),env(safe-area-inset-top))] max-sm:pb-[max(var(--pad-card),env(safe-area-inset-bottom))] max-sm:animate-sheet-in sm:m-auto sm:max-h-[min(88dvh,920px)] sm:w-full sm:max-w-190 sm:rounded-lg sm:animate-dialog-in';

export function Dialog({
  open,
  onOpenChange,
  title,
  description,
  presentation = 'responsive',
  hideClose = false,
  className,
  children,
  footer,
}: DialogProps) {
  const ref = React.useRef<HTMLDialogElement>(null);
  const id = React.useId();
  const titleId = `${id}-title`;
  const descId = description ? `${id}-desc` : undefined;

  React.useEffect(() => {
    const el = ref.current;
    if (!el) return;
    if (open && !el.open) el.showModal();
    if (!open && el.open) el.close();
  }, [open]);

  React.useEffect(() => {
    if (!open) return;
    return lockScroll();
  }, [open]);

  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      aria-describedby={descId}
      onClose={() => onOpenChange(false)}
      onClick={(e) => {
        // 패널 밖(= <dialog> 자신의 영역, 즉 ::backdrop 클릭)만 닫는다
        if (e.target === e.currentTarget) onOpenChange(false);
      }}
      className={cn(
        'overflow-visible border-(length:--bw) border-border bg-surface p-(--pad-card) text-fg shadow-pop',
        'backdrop:bg-overlay',
        presentation === 'sheet' && sheetClasses,
        presentation === 'dialog' && centerClasses,
        presentation === 'responsive' && responsiveClasses,
        presentation === 'document' && documentClasses,
        className,
      )}
    >
      {open ? (
        <>
          {presentation === 'dialog' || presentation === 'document' ? null : (
            <div
              aria-hidden="true"
              className={cn(
                'mx-auto mb-3 h-1 w-10 rounded-xs bg-border-strong',
                presentation === 'responsive' && 'sm:hidden',
              )}
            />
          )}
          <div className="flex shrink-0 items-start justify-between gap-3">
            <h2 id={titleId} className="text-[1.125rem] font-extrabold text-balance">
              {title}
            </h2>
            {hideClose ? null : (
              <button
                type="button"
                onClick={() => onOpenChange(false)}
                aria-label="닫기"
                className="-mt-2 -mr-2 grid size-11 shrink-0 cursor-pointer place-items-center rounded-btn text-fg-muted transition-colors hover:bg-surface-2 hover:text-fg"
              >
                <X aria-hidden="true" className="size-5" />
              </button>
            )}
          </div>
          {description ? (
            <p id={descId} className="mt-1.5 text-body text-fg-muted">
              {description}
            </p>
          ) : null}
          {children ? (
            <div className={cn('mt-4', presentation === 'document' && 'min-h-0 flex-1 overflow-y-auto overscroll-contain')}>
              {children}
            </div>
          ) : null}
          {footer ? (
            <div
              className={cn(
                'mt-5 flex flex-wrap justify-end gap-2',
                presentation !== 'dialog' && 'max-sm:flex-col-reverse max-sm:[&>*]:w-full',
              )}
            >
              {footer}
            </div>
          ) : null}
        </>
      ) : null}
    </dialog>
  );
}

/** 항상 하단에서 올라오는 시트. 3단계 스냅 시트(지도 위)와는 별개로, 모달 시트만 다룬다. */
export function BottomSheet(props: Omit<DialogProps, 'presentation'>) {
  return <Dialog {...props} presentation="sheet" />;
}
