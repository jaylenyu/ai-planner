"use client";

import { Suspense } from "react";
import { AuthDivider, AuthHeading } from "@/components/auth/AuthShell";
import { OAuthButtonList } from "@/components/auth/OAuthButtonList";
import { TurnstileBox } from "@/components/auth/TurnstileBox";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, Input } from "@/components/ui/field";
import { cn } from "@/lib/utils";
import type { EmailVerification } from "../_hooks/useEmailVerification";

/** 1단계: 이메일 + 중복확인 + Turnstile + 인증코드 전송, 그리고 소셜 가입. */
export function EmailStep({ v, error }: { v: EmailVerification; error: string }) {
  const formError = v.emailForm.formState.errors.email?.message;
  // 중복확인이 실패한 메시지(이미 사용 중 등)는 오류, 성공 메시지는 안내로 보인다
  const fieldError = formError ?? (!v.emailChecked && v.emailCheckMessage ? v.emailCheckMessage : undefined);
  const okMessage = !formError && v.emailChecked ? v.emailCheckMessage : "";

  return (
    <>
      <AuthHeading title="이메일 인증" />
      <form onSubmit={v.onStep1Submit} className="grid gap-5">
        <Field label="이메일" error={fieldError}>
          <div className="flex items-start gap-2">
            <Input type="email" autoComplete="email" placeholder="example@email.com" {...v.emailField} onChange={v.onEmailChange} />
            <Button
              variant="ghost"
              onClick={() => void v.onCheckEmail()}
              loading={v.emailCheckLoading}
              className={cn("min-w-26 shrink-0", v.emailChecked && "border-success bg-success-bg text-success hover:bg-success-bg")}
            >
              {v.emailCheckLoading ? "확인중" : v.emailChecked ? "확인완료" : "중복확인"}
            </Button>
          </div>
          {okMessage ? (
            <p role="status" className="text-[0.875rem] font-semibold text-success">
              {okMessage}
            </p>
          ) : null}
        </Field>

        <TurnstileBox key={v.turnstileWidgetKey} onToken={v.setCaptchaToken} />

        {error && <Alert variant="bad">{error}</Alert>}

        <Button type="submit" size="lg" disabled={!v.emailChecked} loading={v.formLoading} className="w-full">
          {v.formLoading ? "전송 중..." : "인증코드 전송"}
        </Button>
      </form>

      <AuthDivider />
      <Suspense fallback={null}>
        <OAuthButtonList actionLabel="가입하기" />
      </Suspense>
    </>
  );
}
