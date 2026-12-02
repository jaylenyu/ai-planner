"use client";

import { useId } from "react";
import type { UseFormReturn } from "react-hook-form";
import { AuthHeading } from "@/components/auth/AuthShell";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Checkbox, Field, FieldError, Input } from "@/components/ui/field";
import type { PasswordForm } from "../schemas";

const policyLinkClass =
  "cursor-pointer font-bold text-brand-700 underline underline-offset-3 hover:text-brand-hover";

/** 4단계: 비밀번호 + 약관 동의(약관 본문은 LegalPolicyDialog). */
export function PasswordStep({
  form,
  onSubmit,
  error,
  loading,
  onOpenPolicy,
}: {
  form: UseFormReturn<PasswordForm>;
  onSubmit: React.FormEventHandler<HTMLFormElement>;
  error: string;
  loading: boolean;
  onOpenPolicy: (type: "terms" | "privacy") => void;
}) {
  const termsErrorId = useId();
  const privacyErrorId = useId();
  const errors = form.formState.errors;

  return (
    <>
      <AuthHeading title="비밀번호 설정" description="이메일 인증이 완료되었습니다." />
      <form onSubmit={onSubmit} className="grid gap-5">
        <Field label="비밀번호" error={errors.password?.message}>
          <Input type="password" autoComplete="new-password" placeholder="8~32자" {...form.register("password")} />
        </Field>

        <Field label="비밀번호 확인" error={errors.passwordConfirm?.message}>
          <Input
            type="password"
            autoComplete="new-password"
            placeholder="비밀번호 재입력"
            {...form.register("passwordConfirm")}
          />
        </Field>

        <div className="grid rounded-md bg-surface-2 px-4 py-1">
          <Checkbox
            aria-invalid={errors.agreedTerms ? true : undefined}
            aria-describedby={errors.agreedTerms ? termsErrorId : undefined}
            label={
              <>
                <button type="button" onClick={() => onOpenPolicy("terms")} className={policyLinkClass}>
                  이용약관
                </button>
                에 동의합니다 <span className="font-bold text-fg-muted">(필수)</span>
              </>
            }
            {...form.register("agreedTerms")}
          />
          {errors.agreedTerms?.message ? (
            <div className="pb-2 pl-8.5">
              <FieldError id={termsErrorId}>{errors.agreedTerms.message}</FieldError>
            </div>
          ) : null}
          <Checkbox
            aria-invalid={errors.agreedPrivacy ? true : undefined}
            aria-describedby={errors.agreedPrivacy ? privacyErrorId : undefined}
            label={
              <>
                <button type="button" onClick={() => onOpenPolicy("privacy")} className={policyLinkClass}>
                  개인정보 처리방침
                </button>
                에 동의합니다 <span className="font-bold text-fg-muted">(필수)</span>
              </>
            }
            {...form.register("agreedPrivacy")}
          />
          {errors.agreedPrivacy?.message ? (
            <div className="pb-2 pl-8.5">
              <FieldError id={privacyErrorId}>{errors.agreedPrivacy.message}</FieldError>
            </div>
          ) : null}
        </div>

        {error && <Alert variant="bad">{error}</Alert>}

        <Button type="submit" size="lg" loading={loading} className="w-full">
          {loading ? "가입 중..." : "회원가입"}
        </Button>
      </form>
    </>
  );
}
