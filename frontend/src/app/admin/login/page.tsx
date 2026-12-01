"use client";

import { Suspense, useEffect, useState, type FormEvent } from "react";
import { useSearchParams } from "next/navigation";
import Link from "next/link";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Field, Input } from "@/components/ui/field";
import { AppLogo } from "@/components/custom/AppLogo";
import { authApi } from "@/lib/api";

function AdminLoginContent() {
  const searchParams = useSearchParams();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [publicLoading, setPublicLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const publicLoginEnabled =
    process.env.NEXT_PUBLIC_ADMIN_PUBLIC_LOGIN_ENABLED === "true";
  const rawRedirect = searchParams.get("redirect") ?? "";
  const redirectPath =
    rawRedirect.startsWith("/") && !rawRedirect.startsWith("//")
      ? rawRedirect
      : "/admin/board";

  useEffect(() => {
    localStorage.removeItem("ai_planner_admin_token");
    localStorage.removeItem("ai_planner_admin_refresh");
  }, []);

  const doLogin = async (loginEmail: string, loginPassword: string) => {
    await authApi.loginAdmin(loginEmail, loginPassword);
    window.location.href = redirectPath;
  };

  const handleSubmit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      await doLogin(email, password);
    } catch (err) {
      setError(err instanceof Error ? err.message : "로그인 실패");
      setLoading(false);
    }
  };

  const handlePublicLogin = async () => {
    setPublicLoading(true);
    setError(null);
    try {
      const res = await fetch("/api/admin/auth/public-login", {
        method: "POST",
      });
      if (!res.ok) {
        const data = (await res.json().catch(() => ({}))) as {
          message?: string;
        };
        throw new Error(data.message ?? "publicadmin 로그인 실패");
      }
      window.location.href = redirectPath;
    } catch (err) {
      setError(err instanceof Error ? err.message : "publicadmin 로그인 실패");
      setPublicLoading(false);
    }
  };

  return (
    <div data-density="compact" className="flex min-h-screen items-center justify-center bg-background px-4 py-10 text-fg">
      <div className="w-full max-w-md">
        <div className="mb-6 text-center">
          <AppLogo size="lg" className="justify-center" />
          <p className="mt-2 text-cell text-fg-muted">관리자 전용 로그인입니다.</p>
        </div>

        <Card className="p-6">
          <h1 className="mb-5 text-[1.25rem]">Admin Login</h1>
          <form onSubmit={handleSubmit} className="grid gap-4">
            <Field label="이메일">
              <Input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
                autoComplete="username"
              />
            </Field>
            <Field label="비밀번호">
              <Input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                autoComplete="current-password"
              />
            </Field>

            {error ? <Alert variant="bad">{error}</Alert> : null}

            <Button type="submit" variant="primary" size="lg" loading={loading} className="w-full">
              {loading ? '로그인 중...' : '관리자 로그인'}
            </Button>
          </form>
          {publicLoginEnabled ? (
            <div className="mt-4 border-t border-border pt-4">
              <Button
                type="button"
                variant="ghost"
                size="md"
                onClick={handlePublicLogin}
                disabled={publicLoading || loading}
                loading={publicLoading}
                className="w-full"
              >
                publicadmin 계정으로 로그인
              </Button>
            </div>
          ) : null}
          <p className="mt-4 text-center text-caption text-fg-muted">
            일반 계정은{" "}
            <Link href="/login" className="font-bold text-brand-700 underline underline-offset-2">
              일반 로그인
            </Link>
            을 사용하세요.
          </p>
        </Card>
      </div>
    </div>
  );
}

export default function AdminLoginPage() {
  return (
    <Suspense fallback={null}>
      <AdminLoginContent />
    </Suspense>
  );
}
