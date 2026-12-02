"use client";

import type { UseFormReturn } from "react-hook-form";
import { AuthHeading } from "@/components/auth/AuthShell";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, Input } from "@/components/ui/field";
import type { NicknameForm } from "../schemas";

/** 3단계: 닉네임. 서버 호출 없이 다음 단계로 넘어간다(가입은 4단계에서 한 번에). */
export function NicknameStep({
  form,
  onSubmit,
  error,
}: {
  form: UseFormReturn<NicknameForm>;
  onSubmit: React.FormEventHandler<HTMLFormElement>;
  error: string;
}) {
  return (
    <>
      <AuthHeading title="닉네임 설정" description="일정과 메모에서 이메일 대신 보여줄 이름입니다." />
      <form onSubmit={onSubmit} className="grid gap-5">
        <Field
          label="닉네임"
          help="2~20자 · 한글, 영문, 숫자, 공백, 밑줄, 하이픈"
          error={form.formState.errors.nickname?.message}
        >
          <Input type="text" maxLength={20} placeholder="예: 데이트러버" {...form.register("nickname")} />
        </Field>

        {error && <Alert variant="bad">{error}</Alert>}

        <Button type="submit" size="lg" className="w-full">
          다음
        </Button>
      </form>
    </>
  );
}
