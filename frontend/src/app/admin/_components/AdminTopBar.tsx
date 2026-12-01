"use client";

import { Check, LogOut, Lock, Menu, UserRound } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { authApi } from "@/lib/api";

export function AdminTopBar({
  adminEmail,
  adminReadOnly,
  onMenuClick,
}: {
  adminEmail: string;
  adminReadOnly: boolean;
  onMenuClick: () => void;
}) {
  const handleLogout = async () => {
    await authApi.logoutAdmin();
    localStorage.removeItem("ai_planner_admin_token");
    localStorage.removeItem("ai_planner_admin_refresh");
    window.location.href = "/admin/login";
  };

  return (
    <header className="sticky top-0 z-30 border-b border-border bg-surface">
      <div className="flex h-14 items-center justify-between gap-3 px-4 lg:px-6">
        <div className="flex min-w-0 items-center gap-2">
          <Button
            type="button"
            variant="ghost"
            size="md"
            iconOnly
            onClick={onMenuClick}
            className="lg:hidden"
            aria-label="메뉴 열기"
          >
            <Menu aria-hidden="true" className="size-4" />
          </Button>
          <p className="truncate text-cell font-extrabold">AI Planner Admin</p>
        </div>
        <div className="flex min-w-0 items-center gap-2 text-cell">
          <UserRound aria-hidden="true" className="hidden size-4 shrink-0 text-fg-muted sm:block" />
          <span className="hidden max-w-[220px] truncate text-fg-muted sm:inline">{adminEmail}</span>
          {adminReadOnly ? (
            <Badge variant="neutral" icon={Lock}>읽기 전용</Badge>
          ) : (
            <Badge variant="ok" icon={Check}>전체 권한</Badge>
          )}
          <Button type="button" variant="ghost" size="sm" onClick={() => void handleLogout()} aria-label="로그아웃">
            <LogOut aria-hidden="true" className="size-4" />
            <span className="max-sm:sr-only">로그아웃</span>
          </Button>
        </div>
      </div>
    </header>
  );
}
