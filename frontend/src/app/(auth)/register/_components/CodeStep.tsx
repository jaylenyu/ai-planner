"use client";

import { ArrowLeft, CheckCircle2 } from "lucide-react";
import { AuthHeading } from "@/components/auth/AuthShell";
import { TurnstileBox } from "@/components/auth/TurnstileBox";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, Input } from "@/components/ui/field";
import { Spinner } from "@/components/ui/spinner";
import type { EmailVerification } from "../_hooks/useEmailVerification";
import type { RegisterTimer } from "../_hooks/useRegisterTimer";
import { formatTime } from "../schemas";

/** 2단계: 6자리 코드(3분 유효, 입력 완료 시 자동 제출) + 재전송(60초 쿨다운, Turnstile 재인증). */
export function CodeStep({
  v,
  timer,
  error,
}: {
  v: EmailVerification;
  timer: RegisterTimer;
  error: string;
}) {
  const { timeLeft, resendCooldown, canResend } = timer;
  const codeError =
    v.codeForm.formState.errors.code?.message ??
    (timeLeft === 0 ? "인증코드가 만료되었습니다. 재전송 해주세요." : undefined);
  const verifying = v.codeSubmitState === "loading";
  const verified = v.codeSubmitState === "success";

  return (
    <>
      <AuthHeading
        title="인증코드 확인"
        description={
          <>
            <b className="font-bold break-all text-fg">{v.email}</b>로 전송된 6자리 코드를 입력해주세요.
          </>
        }
      />
      <button
        type="button"
        onClick={v.goBackToEmailStep}
        disabled={verifying}
        className="-mt-3 mb-3 inline-flex min-h-11 cursor-pointer items-center gap-1.5 text-[0.9375rem] font-bold text-fg-muted transition-colors hover:text-brand-700 disabled:cursor-not-allowed disabled:opacity-40"
      >
        <ArrowLeft className="size-4" aria-hidden="true" />
        이메일 다시 입력
      </button>
      <form onSubmit={v.onStep2Submit} className="grid gap-5">
        <Field label="인증코드" error={codeError}>
          <Input
            type="text"
            inputMode="numeric"
            autoComplete="one-time-code"
            maxLength={6}
            placeholder="000000"
            className="tnum min-h-15 pl-[calc(0.875rem+0.5em)] text-center text-[1.75rem] font-extrabold tracking-[0.5em] placeholder:font-bold placeholder:tracking-[0.5em]"
            {...v.codeForm.register("code")}
          />
          {timeLeft > 0 && (
            <p className="tnum text-[0.875rem] font-bold text-brand-700">남은 시간 {formatTime(timeLeft)}</p>
          )}
        </Field>

        <div className="grid gap-3 rounded-md bg-surface-2 p-4">
          <p className="font-bold">보안 인증</p>
          <p className="text-caption text-fg-muted">
            인증코드를 다시 받으려면 아래 Cloudflare Turnstile 인증을 다시 완료해주세요.
          </p>
          <TurnstileBox key={v.turnstileWidgetKey} onToken={v.setCaptchaToken} />
        </div>

        {error && <Alert variant="bad">{error}</Alert>}

        <Button
          type="submit"
          size="lg"
          disabled={timeLeft === 0 || verified}
          loading={verifying}
          className="w-full disabled:data-[done]:border-success disabled:data-[done]:bg-success-bg disabled:data-[done]:text-success"
          data-done={verified || undefined}
        >
          {verifying ? (
            "확인 중..."
          ) : verified ? (
            <>
              <CheckCircle2 className="size-4.5" aria-hidden="true" />
              <span>인증 완료</span>
            </>
          ) : (
            "인증 확인"
          )}
        </Button>

        <Button
          variant="ghost"
          onClick={v.onResend}
          disabled={!canResend || v.codeSubmitState !== "idle" || v.resendLoading}
          className="w-full"
        >
          {canResend ? (
            v.resendLoading ? (
              <span className="inline-flex items-center gap-2">
                <Spinner />
                <span>재전송 중...</span>
              </span>
            ) : (
              "인증코드 재전송"
            )
          ) : (
            `재전송 가능까지 ${formatTime(resendCooldown)} 대기`
          )}
        </Button>
      </form>
    </>
  );
}
