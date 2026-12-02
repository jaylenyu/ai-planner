"use client";

import { Suspense, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { z } from "zod";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { CheckCircle2 } from "lucide-react";
import { AuthHeading, AuthHeroIcon } from "@/components/auth/AuthShell";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, Input } from "@/components/ui/field";
import { authApi } from "@/lib/api";
import { event } from "@/lib/ga4";
import { useAuthStore } from "@/stores/authStore";

const nicknameSchema = z.object({
  nickname: z
    .string()
    .trim()
    .min(2, "닉네임은 2자 이상 입력해주세요.")
    .max(20, "닉네임은 20자 이하로 입력해주세요.")
    .regex(
      /^[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9]([가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9 _-]*[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9])?$/,
      "한글·영문·숫자·공백·밑줄·하이픈만 사용 가능하며, 첫/끝 글자는 한글·영문·숫자여야 합니다."
    )
    .regex(/[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z]/, "한글 또는 영문이 하나 이상 포함되어야 합니다."),
});

type NicknameForm = z.infer<typeof nicknameSchema>;

const PROVIDER_NAMES: Record<string, string> = {
  google: "Google",
  kakao: "카카오",
  naver: "네이버",
};

function decodeProviderEmail(token: string): string | null {
  try {
    const normalized = token.replace(/-/g, "+").replace(/_/g, "/");
    const padded = normalized.padEnd(Math.ceil(normalized.length / 4) * 4, "=");
    const wrapper = JSON.parse(atob(padded)) as { payload?: string };
    if (!wrapper.payload) return null;
    const payload = JSON.parse(wrapper.payload) as {
      providerEmail?: string | null;
    };
    return payload.providerEmail ?? null;
  } catch {
    return null;
  }
}

function OAuthCompleteContent() {
  const searchParams = useSearchParams();
  // 가입 토큰은 첫 렌더에서 상태로 옮기고 URL 에서는 지운다(effect). 새로고침하면 토큰이 없어 다시 시도해야 한다.
  const [token] = useState(() => searchParams.get("token") ?? "");
  const provider = searchParams.get("provider") ?? "oauth";
  const providerName = PROVIDER_NAMES[provider] ?? provider;
  useEffect(() => {
    const url = new URL(window.location.href);
    if (!url.searchParams.has("token")) return;
    url.searchParams.delete("token");
    window.history.replaceState(null, "", url.pathname + url.search);
  }, []);
  const providerEmail = useMemo(() => decodeProviderEmail(token), [token]);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [completed, setCompleted] = useState(false);
  const [nickname, setNickname] = useState("");

  const form = useForm<NicknameForm>({
    resolver: zodResolver(nicknameSchema),
  });

  const onSubmit = form.handleSubmit(async (data) => {
    if (!token) {
      setError("OAuth 가입 세션이 만료되었습니다. 다시 시도해주세요.");
      return;
    }
    setLoading(true);
    setError("");
    try {
      const trimmedNickname = data.nickname.trim();
      const res = await authApi.completeOAuthSignup(token, trimmedNickname);
      useAuthStore.getState().setTokens(res.access_token, res.refresh_token);
      event("sign_up", { method: provider });
      setNickname(trimmedNickname);
      setCompleted(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "회원가입 실패");
    } finally {
      setLoading(false);
    }
  });

  if (completed) {
    return (
      <div className="grid justify-items-center gap-5 text-center">
        <AuthHeroIcon>
          <CheckCircle2 />
        </AuthHeroIcon>
        <div className="grid gap-2">
          <h1 className="text-[1.5rem] font-extrabold tracking-tight">회원가입이 완료되었습니다</h1>
          <p className="text-[0.9375rem] text-fg-muted">
            {nickname}님, 이제 일정 만들기를 바로 시작할 수 있어요.
          </p>
        </div>
        <Button asChild size="lg" className="w-full">
          <Link href="/plan">일정 만들기</Link>
        </Button>
      </div>
    );
  }

  return (
    <>
      <AuthHeading title="닉네임 설정" description={`${providerName} 계정으로 가입을 완료합니다.`} />

      {providerEmail && (
        <div className="mb-5 rounded-md border-(length:--bw) border-border bg-surface-2 px-4 py-3">
          <p className="text-caption font-bold text-fg-muted">연동된 이메일</p>
          <p className="mt-0.5 font-bold break-all">{providerEmail}</p>
        </div>
      )}

      <form onSubmit={onSubmit} className="grid gap-5">
        <Field
          label="닉네임"
          help="2~20자 · 한글, 영문, 숫자, 공백, 밑줄, 하이픈"
          error={form.formState.errors.nickname?.message}
        >
          <Input type="text" maxLength={20} placeholder="예: 데이트러버" {...form.register("nickname")} />
        </Field>

        {error && <Alert variant="bad">{error}</Alert>}

        <Button type="submit" size="lg" loading={loading} className="w-full">
          가입 완료
        </Button>
      </form>
    </>
  );
}

export default function OAuthCompletePage() {
  return (
    <Suspense fallback={null}>
      <OAuthCompleteContent />
    </Suspense>
  );
}
