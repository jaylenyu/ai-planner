import * as React from 'react';
import { Card } from '@/components/ui/card';
import { cn } from '@/lib/utils';

type AppCardVariant = 'default' | 'sunken' | 'ghost' | 'brand-tint';
type AppCardPadding = 'none' | 'sm' | 'md' | 'lg';

interface AppCardProps extends React.HTMLAttributes<HTMLDivElement> {
  variant?: AppCardVariant;
  padding?: AppCardPadding;
  hoverable?: boolean;
}

// 호환 래퍼: ui/card 로 위임한다. padding 은 기존 값을 유지한다(새 코드는 ui/card 의 --pad-card 를 쓴다).
const paddingMap: Record<AppCardPadding, string> = {
  none: 'p-0',
  sm: 'p-4',
  md: 'p-5 sm:p-6',
  lg: 'p-5 sm:p-8',
};

const variantMap: Record<AppCardVariant, string> = {
  default: '',
  sunken: 'bg-surface-2 shadow-none',
  ghost: 'bg-transparent shadow-none',
  'brand-tint': 'bg-brand-50 border-brand-100 shadow-none',
};

export function AppCard({
  variant = 'default',
  padding = 'md',
  hoverable = false,
  className,
  children,
  ...props
}: AppCardProps) {
  return (
    <Card
      interactive={hoverable}
      className={cn(variantMap[variant], paddingMap[padding], className)}
      {...props}
    >
      {children}
    </Card>
  );
}
