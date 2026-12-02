import * as React from 'react';

import { cn } from '@/lib/utils';

/** 색은 currentColor, 크기는 글자 크기(em)에 비례한다. 단독으로 쓸 때는 label 로 상태를 알린다. */
export function Spinner({
  className,
  label,
  ...props
}: React.HTMLAttributes<HTMLSpanElement> & { label?: string }) {
  return (
    <span
      role={label ? 'status' : undefined}
      aria-label={label}
      aria-hidden={label ? undefined : true}
      className={cn(
        'inline-block size-[1.1em] shrink-0 animate-spin rounded-full border-[0.17em] border-current border-r-transparent',
        className,
      )}
      {...props}
    />
  );
}
