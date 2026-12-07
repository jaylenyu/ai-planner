import * as React from 'react';
import { cva, type VariantProps } from 'class-variance-authority';
import { Check, type LucideIcon } from 'lucide-react';

import { cn } from '@/lib/utils';
import { TYPE_META, TypeIcon, type PlanItemType } from '@/components/ui/type-icon';

const badgeVariants = cva(
  'inline-flex min-h-6 items-center gap-1.5 rounded-chip px-2.5 text-label font-bold whitespace-nowrap',
  {
    variants: {
      variant: {
        ok: 'bg-success-bg text-success',
        warn: 'bg-warning-bg text-warning',
        bad: 'bg-danger-bg text-danger',
        neutral: 'bg-surface-2 text-fg-muted',
        /** 데이트/여행 같은 출처 표시용 테두리 배지 */
        outline: 'border border-border-strong bg-surface text-fg-muted',
      },
    },
    defaultVariants: { variant: 'neutral' },
  },
);

export interface BadgeProps extends React.HTMLAttributes<HTMLSpanElement>, VariantProps<typeof badgeVariants> {
  /** 있으면 점 대신 아이콘. 색 외에 모양으로도 상태를 구분하게 한다. */
  icon?: LucideIcon;
}

/** 상태 배지. 색만으로 의미를 전하지 않도록 점 또는 아이콘 + 라벨 텍스트를 항상 함께 쓴다. */
function Badge({ className, variant, icon: Icon, children, ...props }: BadgeProps) {
  return (
    <span className={cn(badgeVariants({ variant }), variant !== 'outline' && 'pl-2', className)} {...props}>
      {variant === 'outline' ? null : Icon ? (
        <Icon aria-hidden="true" className="size-3.5" />
      ) : (
        <span aria-hidden="true" className="size-1.75 rounded-full bg-current" />
      )}
      {children}
    </span>
  );
}

export const typeColor: Record<PlanItemType, string> = {
  food: '[--c:var(--type-food)]',
  cafe: '[--c:var(--type-cafe)]',
  activity: '[--c:var(--type-activity)]',
  attraction: '[--c:var(--type-attraction)]',
  rest: '[--c:var(--type-rest)]',
};

type ChipBase = {
  /** 일정 유형이면 색 + 아이콘 + 라벨이 자동으로 들어간다. 없으면 중립 칩. */
  type?: PlanItemType;
  className?: string;
  children?: React.ReactNode;
};

export type ChipProps = ChipBase &
  (
    | ({ pressed?: undefined } & Omit<React.HTMLAttributes<HTMLSpanElement>, keyof ChipBase>)
    | ({
        /** 정의되면 토글 버튼(aria-pressed)으로 렌더. 터치 영역 44px. */
        pressed: boolean;
      } & Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, keyof ChipBase | 'type'>)
  );

const chipBase =
  'inline-flex min-h-7 items-center gap-1.5 rounded-chip py-0.5 pr-3 pl-2.25 text-caption font-bold whitespace-nowrap text-(color:--c) [--c:var(--fg-muted)] bg-[color-mix(in_srgb,var(--c)_12%,var(--surface))]';

/** 일정 유형 칩 또는 필터 칩. type 을 주면 라벨/아이콘/색이 유형에서 온다. */
export function Chip({ type, pressed, className, children, ...props }: ChipProps) {
  const content = (
    <>
      {type ? <TypeIcon type={type} /> : null}
      {children ?? (type ? TYPE_META[type].label : null)}
      {pressed ? <Check aria-hidden="true" className="size-4" /> : null}
    </>
  );
  const color = type ? typeColor[type] : undefined;
  if (pressed === undefined) {
    return (
      <span className={cn(chipBase, color, className)} {...(props as React.HTMLAttributes<HTMLSpanElement>)}>
        {content}
      </span>
    );
  }
  return (
    <button
      type="button"
      aria-pressed={pressed}
      className={cn(
        chipBase,
        color,
        'min-h-9 cursor-pointer border-(length:--bw) border-transparent px-3 transition-colors duration-(--dur-fast) pointer-coarse:min-h-11 pointer-coarse:px-3.5',
        // 배경 틴트를 12% 보다 진하게 하면 라이트에서 food/attraction 글자 대비가 4.5:1 아래로 내려간다.
        // 그래서 hover/선택은 배경 대신 테두리 + 체크 아이콘으로 표시한다.
        'hover:border-[color-mix(in_srgb,var(--c)_45%,transparent)]',
        'aria-pressed:border-(--c) aria-pressed:ring-1 aria-pressed:ring-(--c)',
        className,
      )}
      {...(props as React.ButtonHTMLAttributes<HTMLButtonElement>)}
    >
      {content}
    </button>
  );
}

export { Badge, badgeVariants };
