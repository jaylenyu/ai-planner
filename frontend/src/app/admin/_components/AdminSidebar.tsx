'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import {
  BarChart3,
  ChartNoAxesColumnIncreasing,
  CreditCard,
  LayoutDashboard,
  MapPin,
  Logs,
  Shield,
  Users,
  WalletCards,
  WandSparkles,
} from 'lucide-react';
import { cn } from '@/lib/utils';

type NavItem = {
  href: string;
  label: string;
  icon: React.ElementType;
};

type NavSection = {
  title: string;
  items: NavItem[];
};

const sections: NavSection[] = [
  {
    title: '대시보드',
    items: [{ href: '/admin/board', label: '개요', icon: LayoutDashboard }],
  },
  {
    title: '유저 관리',
    items: [
      { href: '/admin/users', label: '사용자', icon: Users },
      { href: '/admin/billing', label: '구독·결제', icon: CreditCard },
      { href: '/admin/plans', label: '플랜', icon: BarChart3 },
    ],
  },
  {
    title: '운영',
    items: [
      { href: '/admin/ops/logs', label: '로그', icon: Logs },
      { href: '/admin/ops/cost', label: '비용', icon: WalletCards },
      { href: '/admin/ops/sentry', label: 'Sentry', icon: Shield },
      { href: '/admin/ops/api-usage', label: 'API 사용량', icon: WandSparkles },
      {
        href: '/admin/ops/ga4',
        label: 'GA4 Analytics',
        icon: ChartNoAxesColumnIncreasing,
      },
    ],
  },
];

export function AdminSidebar({
  onNavigate,
  variant = 'sidebar',
}: {
  onNavigate?: () => void;
  variant?: 'sidebar' | 'drawer';
}) {
  const pathname = usePathname();
  const drawer = variant === 'drawer';

  return (
    <div className="flex h-full min-h-0 flex-col">
      {drawer ? null : (
        <div className="flex h-14 shrink-0 items-center gap-2.5 border-b border-border px-4">
          <span aria-hidden="true" className="grid size-7 place-items-center rounded-md bg-brand-600 text-on-brand">
            <MapPin className="size-4" />
          </span>
          <div className="leading-tight">
            <p className="text-label text-fg-muted">AI Planner</p>
            <p className="text-cell font-extrabold">운영 콘솔</p>
          </div>
        </div>
      )}

      <nav aria-label="관리 메뉴" className="min-h-0 flex-1 overflow-y-auto py-2">
        {sections.map((section) => (
          <div key={section.title} className="mb-1">
            <p className="px-4 pt-3 pb-1 text-label font-bold text-fg-muted">{section.title}</p>
            {section.items.map((item) => {
              const active = pathname === item.href || pathname.startsWith(`${item.href}/`);
              const Icon = item.icon;
              return (
                <Link
                  key={item.href}
                  href={item.href}
                  onClick={onNavigate}
                  aria-current={active ? 'page' : undefined}
                  className={cn(
                    'relative flex min-h-(--ctl-md) items-center gap-2.5 px-4 text-cell transition-colors duration-(--dur-fast)',
                    active
                      ? 'bg-brand-50 font-bold text-brand-700'
                      : 'text-fg-muted hover:bg-surface-2 hover:text-fg',
                  )}
                >
                  {active && <span aria-hidden="true" className="absolute inset-y-0 left-0 w-[3px] bg-brand-600" />}
                  <Icon aria-hidden="true" className="size-4 shrink-0" />
                  {item.label}
                </Link>
              );
            })}
          </div>
        ))}
      </nav>

      {drawer ? null : (
        <p className="shrink-0 border-t border-border px-4 py-3 text-label text-fg-muted">
          모바일에서는 조회용 화면으로만 제공됩니다.
        </p>
      )}
    </div>
  );
}
