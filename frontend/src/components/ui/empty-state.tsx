import * as React from 'react';

import { cn } from '@/lib/utils';

/** 토큰 색만 쓰는 장식 일러스트 2종. 의미는 제목/설명 텍스트가 전한다. */
function ListIllustration() {
  return (
    <svg viewBox="0 0 200 140" fill="none" aria-hidden="true" className="h-auto w-full">
      <rect x="40" y="18" width="120" height="104" rx="14" className="fill-surface-2 stroke-border-strong" strokeWidth="2" />
      <circle cx="68" cy="48" r="9" className="fill-brand-200" />
      <rect x="86" y="42" width="56" height="12" rx="6" className="fill-border" />
      <circle cx="68" cy="76" r="9" className="fill-brand-200" />
      <rect x="86" y="70" width="44" height="12" rx="6" className="fill-border" />
      <circle cx="68" cy="104" r="9" className="fill-brand-200" />
      <rect x="86" y="98" width="50" height="12" rx="6" className="fill-border" />
      <circle cx="160" cy="112" r="20" className="fill-surface stroke-brand-500" strokeWidth="3" />
      <path d="M160 103v18M151 112h18" className="stroke-brand-600" strokeWidth="3" strokeLinecap="round" />
    </svg>
  );
}

function SearchIllustration() {
  return (
    <svg viewBox="0 0 200 140" fill="none" aria-hidden="true" className="h-auto w-full">
      <path d="M30 104 C60 60 90 120 120 70 S170 50 176 40" className="stroke-border-strong" strokeWidth="3" strokeDasharray="2 8" strokeLinecap="round" />
      <circle cx="30" cy="104" r="7" className="fill-brand-300" />
      <circle cx="176" cy="40" r="7" className="fill-accent" />
      <circle cx="96" cy="68" r="30" className="fill-surface stroke-brand-500" strokeWidth="4" />
      <path d="M118 90l22 22" className="stroke-brand-600" strokeWidth="6" strokeLinecap="round" />
      <path d="M86 68h20" className="stroke-fg-muted" strokeWidth="3" strokeLinecap="round" />
    </svg>
  );
}

const ILLUSTRATIONS = { list: ListIllustration, search: SearchIllustration };

export interface EmptyStateProps extends Omit<React.HTMLAttributes<HTMLDivElement>, 'title'> {
  /** list: 아직 데이터가 없음, search: 조건에 맞는 결과가 없음 */
  illustration?: keyof typeof ILLUSTRATIONS | null;
  title: React.ReactNode;
  description?: React.ReactNode;
  /** CTA 버튼 영역 */
  action?: React.ReactNode;
}

export function EmptyState({ illustration = 'list', title, description, action, className, ...props }: EmptyStateProps) {
  const Art = illustration ? ILLUSTRATIONS[illustration] : null;
  return (
    <div className={cn('grid content-start justify-items-center gap-2 px-4 py-6 text-center', className)} {...props}>
      {Art ? (
        <div className="w-full max-w-50">
          <Art />
        </div>
      ) : null}
      <h3 className="text-[1.125rem] font-extrabold text-balance">{title}</h3>
      {description ? <p className="max-w-[34ch] text-body text-balance text-fg-muted">{description}</p> : null}
      {action ? <div className="mt-2">{action}</div> : null}
    </div>
  );
}
