import * as React from 'react';
import { Slot } from '@radix-ui/react-slot';

import { cn } from '@/lib/utils';

export interface CardProps extends React.HTMLAttributes<HTMLElement> {
  /** 링크/버튼 카드: 호버 시 살짝 뜬다. asChild 로 <a>/<Link> 에 입힌다. */
  interactive?: boolean;
  /** 선택된 카드(라디오 카드 등). 색만으로 구분하지 않도록 사용처에서 체크 아이콘을 함께 둔다. */
  selected?: boolean;
  asChild?: boolean;
}

const Card = React.forwardRef<HTMLElement, CardProps>(
  ({ className, interactive, selected, asChild, ...props }, ref) => {
    const Comp = asChild ? Slot : 'div';
    return (
      <Comp
        ref={ref as never}
        className={cn(
          'block min-w-0 rounded-lg border-(length:--bw) border-border bg-surface p-(--pad-card) text-fg shadow-card',
          interactive &&
            'cursor-pointer no-underline transition duration-(--dur-base) ease-out-soft hover:-translate-y-0.5 hover:border-border-strong',
          selected && 'border-brand-500 bg-brand-50',
          className,
        )}
        {...props}
      />
    );
  },
);
Card.displayName = 'Card';

const CardHeader = ({ className, ...props }: React.HTMLAttributes<HTMLDivElement>) => (
  <div className={cn('mb-(--gap-card) flex flex-col gap-1', className)} {...props} />
);

const CardTitle = ({ className, ...props }: React.HTMLAttributes<HTMLHeadingElement>) => (
  <h3 className={cn('text-[1rem] font-extrabold text-fg', className)} {...props} />
);

const CardDescription = ({ className, ...props }: React.HTMLAttributes<HTMLParagraphElement>) => (
  <p className={cn('text-body text-fg-muted', className)} {...props} />
);

const CardContent = ({ className, ...props }: React.HTMLAttributes<HTMLDivElement>) => (
  <div className={cn(className)} {...props} />
);

const CardFooter = ({ className, ...props }: React.HTMLAttributes<HTMLDivElement>) => (
  <div className={cn('mt-(--gap-card) flex items-center gap-2', className)} {...props} />
);

export { Card, CardHeader, CardTitle, CardDescription, CardContent, CardFooter };
