"use client";

import { useEffect, useRef } from "react";
import Link from "next/link";
import { CheckCircle2 } from "lucide-react";
import confetti from "canvas-confetti";
import { AuthHeroIcon } from "@/components/auth/AuthShell";
import { Button } from "@/components/ui/button";

/** 5단계: 가입 완료 요약 + confetti. */
export function SuccessStep({
  email,
  nickname,
  registeredAt,
  redirectPath,
}: {
  email?: string | null;
  nickname: string;
  registeredAt: string;
  redirectPath: string;
}) {
  const confettiFiredRef = useRef(false);

  useEffect(() => {
    if (confettiFiredRef.current) return;
    confettiFiredRef.current = true;
    // 움직임 줄이기를 켠 사용자에게는 보여주지 않는다
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    // 팔레트 토큰에서 읽어 라이트/다크 모두 맞춘다 (canvas-confetti 는 CSS 변수를 못 읽는다)
    const styles = getComputedStyle(document.documentElement);
    const colors = ["--brand-300", "--brand-500", "--accent", "--brand-200"]
      .map((name) => styles.getPropertyValue(name).trim())
      .filter(Boolean);
    void confetti({
      particleCount: 130,
      spread: 80,
      startVelocity: 34,
      origin: { y: 0.65 },
      colors,
    });
  }, []);

  return (
    <div className="grid justify-items-center gap-5 text-center">
      <AuthHeroIcon>
        <CheckCircle2 />
      </AuthHeroIcon>

      <div className="grid gap-2">
        <h1 className="text-[1.5rem] font-extrabold tracking-tight">회원가입이 완료되었습니다</h1>
        <p className="text-[0.9375rem] text-fg-muted">이제 일정 만들기를 바로 시작할 수 있어요.</p>
      </div>

      <dl className="grid w-full gap-3 rounded-md bg-surface-2 px-5 py-4 text-left">
        <div>
          <dt className="text-caption font-bold text-fg-muted">닉네임</dt>
          <dd className="mt-0.5 font-bold break-all">{nickname}</dd>
        </div>
        {email && (
          <div>
            <dt className="text-caption font-bold text-fg-muted">가입 이메일</dt>
            <dd className="mt-0.5 font-bold break-all">{email}</dd>
          </div>
        )}
        <div>
          <dt className="text-caption font-bold text-fg-muted">가입 일시</dt>
          <dd className="tnum mt-0.5 font-bold">{registeredAt}</dd>
        </div>
      </dl>

      <Button asChild size="lg" className="w-full">
        <Link href={redirectPath}>일정 만들기</Link>
      </Button>
    </div>
  );
}
