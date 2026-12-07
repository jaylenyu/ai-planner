"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useAuth } from "@/hooks/useAuth";
import { getAuthUser } from "@/lib/auth";
import { AppLogo } from "@/components/custom/AppLogo";
import { NotificationBell } from "@/components/notification/NotificationBell";
import { UserMenu } from "@/components/user/UserMenu";
import { Button } from "@/components/ui/button";
import { ThemeToggle } from "@/components/ui/ThemeToggle";
import {
  LayoutDashboard,
  CalendarPlus,
  Archive,
  Users,
  LogOut,
  Crown,
  User,
  Settings,
} from "lucide-react";

/** 현재 경로가 이 탭에 해당하는지. /workspace 와 /workspace/settings 는 서로 겹치지 않게 구분한다. */
function useIsActive(href: string) {
  const pathname = usePathname();
  if (href === "/library") {
    return pathname === "/library" || pathname.startsWith("/library/plans/");
  }
  if (href === "/workspace") {
    return pathname === "/workspace" || pathname.startsWith("/workspace/plans/");
  }
  if (href === "/workspace/settings") {
    return pathname.startsWith("/workspace/settings");
  }
  return pathname === href || pathname.startsWith(href + "/");
}

function NavLink({ href, children }: { href: string; children: React.ReactNode }) {
  const isActive = useIsActive(href);

  return (
    <Link
      href={href}
      aria-current={isActive ? "page" : undefined}
      className={`relative inline-flex h-full items-center whitespace-nowrap px-0.5 text-sm transition-colors after:absolute after:inset-x-0 after:-bottom-px after:h-0.5 after:bg-brand-600 after:transition-opacity after:duration-(--dur-fast) after:content-[''] ${
        isActive
          ? "font-bold text-fg after:opacity-100"
          : "font-medium text-fg-muted after:opacity-0 hover:text-fg"
      }`}
    >
      {children}
    </Link>
  );
}

function MobileTab({
  href,
  icon,
  label,
}: {
  href: string;
  icon: React.ReactNode;
  label: string;
}) {
  const isActive = useIsActive(href);

  return (
    <Link
      href={href}
      aria-current={isActive ? "page" : undefined}
      className={`flex min-h-14 min-w-0 flex-1 flex-col items-center justify-center gap-0.5 rounded-sm transition-colors ${
        isActive ? "font-bold text-brand-700" : "font-medium text-fg-muted"
      }`}
    >
      {icon}
      <span className="text-label leading-tight">{label}</span>
    </Link>
  );
}

const iconButtonClass =
  "flex size-11 items-center justify-center rounded-pill text-fg-muted transition-colors hover:bg-surface-2 active:bg-surface-2";

export function GlobalNav() {
  const router = useRouter();
  const { isLoggedIn, hydrated, logout } = useAuth();
  const authUser = getAuthUser();
  const isAdmin = authUser?.role === "ADMIN";

  const handleLogout = async () => {
    await logout();
    router.replace("/login");
  };

  return (
    <>
      {/* 상단 바 */}
      <header className="sticky top-0 z-50 border-b border-border bg-surface/90 backdrop-blur">
        <div className="mx-auto flex min-h-13 max-w-6xl items-center justify-between gap-3 px-4 sm:px-6">
          <AppLogo size="md" showSubtitle />

          {/* 모바일/태블릿(<1024px): 알림 + 테마 + 마이페이지 + 로그아웃. 주 메뉴는 하단 탭 바 */}
          <div className="flex items-center gap-0.5 lg:hidden">
            {/* CLS 방지: hydration 전에 동일한 크기의 placeholder 렌더링 */}
            {!hydrated ? (
              <>
                <div className="size-11" />
                <div className="size-11" />
                <div className="size-11" />
              </>
            ) : isLoggedIn ? (
              <>
                <NotificationBell />
                <ThemeToggle compact />
                <button
                  type="button"
                  onClick={() => router.push("/mypage")}
                  className={iconButtonClass}
                  aria-label="마이페이지"
                >
                  <User className="size-5" aria-hidden="true" />
                </button>
                <button
                  type="button"
                  onClick={handleLogout}
                  className={iconButtonClass}
                  aria-label="로그아웃"
                >
                  <LogOut className="size-5" aria-hidden="true" />
                </button>
              </>
            ) : (
              <>
                <ThemeToggle compact />
                <Link
                  href="/login"
                  className="flex h-11 items-center px-3 text-sm font-medium text-fg-muted transition-colors hover:text-fg"
                >
                  로그인
                </Link>
              </>
            )}
          </div>

          {/* 데스크톱 메뉴 (>=1024px) */}
          <nav aria-label="주요 메뉴" className="hidden items-stretch gap-5 self-stretch lg:flex">
            {!hydrated ? null : isLoggedIn ? (
              <>
                <NavLink href="/dashboard">대시보드</NavLink>
                <NavLink href="/plan">일정 만들기</NavLink>
                <NavLink href="/library">보관함</NavLink>
                <NavLink href="/workspace">커플 플랜</NavLink>
                <NavLink href="/workspace/settings">공유설정</NavLink>
                {isAdmin && <NavLink href="/admin">관리자</NavLink>}
                <NavLink href="/subscribe">구독</NavLink>
                <div className="flex items-center gap-3">
                  <NotificationBell />
                  <ThemeToggle />
                  <UserMenu />
                </div>
              </>
            ) : (
              <div className="flex items-stretch gap-4">
                <div className="flex items-center">
                  <ThemeToggle />
                </div>
                <NavLink href="/login">로그인</NavLink>
                <div className="flex items-center">
                  <Button asChild size="sm">
                    <Link href="/register">시작하기</Link>
                  </Button>
                </div>
              </div>
            )}
          </nav>
        </div>
      </header>

      {/* 모바일/태블릿 하단 탭 바 */}
      {hydrated && isLoggedIn && (
        <nav
          aria-label="하단 메뉴"
          data-bottom-tabbar
          className="fixed bottom-0 left-0 right-0 z-50 border-t border-border bg-surface lg:hidden"
        >
          <div className="mx-auto flex max-w-xl items-stretch justify-around px-1 safe-area-pb">
            <MobileTab href="/dashboard" icon={<LayoutDashboard className="size-5" aria-hidden="true" />} label="홈" />
            <MobileTab href="/plan" icon={<CalendarPlus className="size-5" aria-hidden="true" />} label="일정" />
            <MobileTab href="/library" icon={<Archive className="size-5" aria-hidden="true" />} label="보관함" />
            <MobileTab href="/workspace" icon={<Users className="size-5" aria-hidden="true" />} label="플랜" />
            <MobileTab href="/workspace/settings" icon={<Settings className="size-5" aria-hidden="true" />} label="공유설정" />
            <MobileTab href="/subscribe" icon={<Crown className="size-5" aria-hidden="true" />} label="구독" />
          </div>
        </nav>
      )}
    </>
  );
}
