import { Skeleton } from '@/components/ui/skeleton';
import { cn } from '@/lib/utils';

export interface RouteLoadingProps {
  /** cards: 카드 목록, table: 표/차트 중심 화면(admin), form: 폼 화면 */
  variant?: 'cards' | 'table' | 'form';
  label?: string;
  /** 이미 <main> 안에 렌더링되는 화면(admin)이면 true: div 로 그린다. */
  embedded?: boolean;
  className?: string;
}

/**
 * loading.tsx 공통 스켈레톤(단색 pulse). 서버 컴포넌트라 어디서든 쓴다.
 * 스켈레톤은 aria-hidden 이고, 영역에 aria-busy 와 sr-only 문구로 상태를 알린다.
 */
export function RouteLoading({ variant = 'cards', label = '불러오는 중입니다', embedded = false, className }: RouteLoadingProps) {
  const Wrapper = embedded ? 'div' : 'main';
  return (
    <Wrapper
      id={embedded ? undefined : 'main'}
      aria-busy="true"
      className={cn(!embedded && 'mx-auto w-full max-w-6xl px-4 py-6 sm:px-6 sm:py-8', className)}
    >
      <p role="status" className="sr-only">
        {label}
      </p>
      <Skeleton className="mb-2 h-8 w-48 max-w-full" />
      <Skeleton className="mb-6 h-4 w-72 max-w-full" />
      {variant === 'cards' ? (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {[0, 1, 2, 3, 4, 5].map((i) => (
            <Skeleton key={i} className="h-36 rounded-md" />
          ))}
        </div>
      ) : null}
      {variant === 'table' ? (
        <div className="grid gap-3">
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            {[0, 1, 2, 3].map((i) => (
              <Skeleton key={i} className="h-24 rounded-md" />
            ))}
          </div>
          {[0, 1, 2, 3, 4, 5].map((i) => (
            <Skeleton key={i} className="h-11" />
          ))}
        </div>
      ) : null}
      {variant === 'form' ? (
        <div className="grid max-w-xl gap-5">
          {[0, 1, 2].map((i) => (
            <div key={i} className="grid gap-2">
              <Skeleton className="h-4 w-24" />
              <Skeleton className="h-11" />
            </div>
          ))}
          <Skeleton className="h-11 w-32 rounded-btn" />
        </div>
      ) : null}
    </Wrapper>
  );
}
