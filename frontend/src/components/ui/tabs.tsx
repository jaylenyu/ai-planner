'use client';

import * as React from 'react';
import * as TabsPrimitive from '@radix-ui/react-tabs';

import { cn } from '@/lib/utils';

/**
 * <Tabs variant> 를 주지 않으면 기존(레거시) 모양 그대로다(app/page.tsx 가 사용 중).
 * variant="pill" 은 새 pill 탭, variant="underline" 은 폭이 넓은 페이지용 밑줄 탭이다.
 */
type TabsVariant = 'pill' | 'underline' | undefined;
const VariantContext = React.createContext<TabsVariant>(undefined);

const Tabs = React.forwardRef<
  React.ElementRef<typeof TabsPrimitive.Root>,
  React.ComponentPropsWithoutRef<typeof TabsPrimitive.Root> & { variant?: 'pill' | 'underline' }
>(({ variant, ...props }, ref) => (
  <VariantContext.Provider value={variant}>
    <TabsPrimitive.Root ref={ref} {...props} />
  </VariantContext.Provider>
));
Tabs.displayName = 'Tabs';

const TabsList = React.forwardRef<
  React.ElementRef<typeof TabsPrimitive.List>,
  React.ComponentPropsWithoutRef<typeof TabsPrimitive.List>
>(({ className, ...props }, ref) => {
  const variant = React.useContext(VariantContext);
  return (
    <TabsPrimitive.List
      ref={ref}
      className={cn(
        variant === 'pill' && 'inline-flex flex-wrap items-center gap-1 rounded-btn bg-surface-2 p-1',
        variant === 'underline' && 'flex gap-1 overflow-x-auto border-b border-border',
        !variant && 'inline-flex h-10 items-center justify-center rounded-md bg-muted p-1 text-muted-foreground',
        className,
      )}
      {...props}
    />
  );
});
TabsList.displayName = TabsPrimitive.List.displayName;

const TabsTrigger = React.forwardRef<
  React.ElementRef<typeof TabsPrimitive.Trigger>,
  React.ComponentPropsWithoutRef<typeof TabsPrimitive.Trigger>
>(({ className, ...props }, ref) => {
  const variant = React.useContext(VariantContext);
  return (
    <TabsPrimitive.Trigger
      ref={ref}
      className={cn(
        variant === 'pill' &&
          'inline-flex min-h-(--ctl-sm) cursor-pointer items-center justify-center rounded-btn px-4 text-(length:--fs-btn) font-(weight:--fw-btn) whitespace-nowrap text-fg-muted transition-colors hover:text-fg disabled:pointer-events-none disabled:opacity-50 data-[state=active]:bg-surface data-[state=active]:text-brand-700 data-[state=active]:shadow-[0_1px_2px_rgb(var(--shadow-rgb)/0.18)]',
        variant === 'underline' &&
          '-mb-px inline-flex min-h-11 cursor-pointer items-center justify-center border-b-2 border-transparent px-4 text-(length:--fs-btn) font-(weight:--fw-btn) whitespace-nowrap text-fg-muted transition-colors hover:text-fg disabled:pointer-events-none disabled:opacity-50 data-[state=active]:border-brand-600 data-[state=active]:text-brand-700',
        !variant &&
          'inline-flex items-center justify-center whitespace-nowrap rounded-sm px-3 py-1.5 text-sm font-medium ring-offset-background transition-all focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:pointer-events-none disabled:opacity-50 data-[state=active]:bg-background data-[state=active]:text-foreground data-[state=active]:shadow-sm',
        className,
      )}
      {...props}
    />
  );
});
TabsTrigger.displayName = TabsPrimitive.Trigger.displayName;

const TabsContent = React.forwardRef<
  React.ElementRef<typeof TabsPrimitive.Content>,
  React.ComponentPropsWithoutRef<typeof TabsPrimitive.Content>
>(({ className, ...props }, ref) => {
  const variant = React.useContext(VariantContext);
  return (
    <TabsPrimitive.Content
      ref={ref}
      className={cn(
        'mt-2',
        // 레거시(variant 없음)는 기존 클래스 유지. 새 변형은 전역 :focus-visible 링을 그대로 쓴다.
        !variant &&
          'ring-offset-background focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2',
        className,
      )}
      {...props}
    />
  );
});
TabsContent.displayName = TabsPrimitive.Content.displayName;

export { Tabs, TabsList, TabsTrigger, TabsContent };
