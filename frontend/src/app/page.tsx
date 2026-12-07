import { cookies } from "next/headers";
import { MONTHLY_AMOUNT_DISPLAY } from "@/config/billing";
import { redirect } from "next/navigation";
import Link from "next/link";
import { ArrowRight, Compass, MapIcon, MessageCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ProductPreview } from "@/components/landing/product-preview";
import { StepList } from "@/components/landing/step-list";
import { SpecList } from "@/components/landing/spec-list";

// ── Static data ────────────────────────────────────────────────────────────────

const features = [
  {
    title: "자연어 일정 생성",
    body: "한 줄만 적으면 AI가 장소와 흐름을 읽고 데이트 코스나 당일치기 일정을 제안해요.",
    icon: MessageCircle,
  },
  {
    title: "시간 흐름 + 동선 최적화",
    body: "점심, 카페, 저녁, 산책 같은 흐름과 이동 시간을 함께 따져 자연스러운 코스를 만들어요.",
    icon: MapIcon,
  },
  {
    title: "보관함과 커플 공유",
    body: "저장한 일정은 보관함에서 관리하고, 커플 플랜으로 일정과 메모를 함께 쓸 수 있어요.",
    icon: Compass,
  },
];

const stats = [
  { label: "일정 만들기와 보관함", value: "무료", detail: "생성 · 저장 · 카테고리 · 삭제" },
  {
    label: "커플 플랜 공유",
    value: `월 ${MONTHLY_AMOUNT_DISPLAY}`,
    detail: "파트너 초대 · 공유 일정 · 메모 · 수정",
    paid: true,
  },
];

const steps = [
  {
    num: "01",
    label: "아이디어",
    title: "상황만 말하면 됩니다",
    description:
      '"이번 주말 홍대에서 6시간 데이트"처럼 한 줄만 적으면 AI가 키워드를 뽑고 후보 장소를 찾아요.',
  },
  {
    num: "02",
    label: "다듬기",
    title: "보관함에 저장하고 다듬기",
    description:
      "마음에 드는 일정은 보관함에 저장하고, 장소를 추가·수정·삭제하며 다듬을 수 있어요.",
  },
  {
    num: "03",
    label: "공유",
    title: "파트너와 함께 관리하기",
    description:
      "구독하면 커플 플랜을 만들고 파트너를 초대해 일정과 메모를 함께 관리할 수 있어요.",
  },
];

// ── Page ───────────────────────────────────────────────────────────────────────

export default async function Home() {
  const cookieStore = await cookies();
  const token = cookieStore.get("ai_planner_token")?.value;
  if (token) {
    redirect("/dashboard");
  }

  return (
    <div className="min-h-screen bg-bg text-fg break-keep">
      <main id="main">
        {/* ── HERO ── */}
        <section
          className="bg-hero border-b-(length:--bw) border-border"
          aria-labelledby="hero-heading"
        >
          <div className="mx-auto grid max-w-280 items-center gap-10 px-4 py-[clamp(2.5rem,6vw,4rem)] sm:px-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,34rem)] lg:gap-14">
            <div className="grid justify-items-start gap-6">
              <h1
                id="hero-heading"
                className="max-w-[12em] text-balance text-display font-extrabold animate-fade-in-up"
              >
                한 줄이면
                <br />
                <em className="not-italic text-brand-700">오늘의 코스</em>가<br />
                완성돼요.
              </h1>
              <p className="max-w-[30em] text-balance text-lg leading-[1.7] text-fg-muted animate-fade-in-up">
                가고 싶은 동네와 하고 싶은 것을 말하면, AI가 장소와 동선과
                시간표를 짜 줘요. 마음에 들면 보관함에 저장하고 파트너와 함께
                다듬을 수 있어요.
              </p>
              <div className="flex w-full flex-col gap-3 sm:w-auto sm:flex-row animate-fade-in-up">
                <Button asChild size="lg">
                  <Link href="/register">
                    무료로 시작하기
                    <ArrowRight className="size-4.5" aria-hidden="true" />
                  </Link>
                </Button>
                <Button asChild variant="ghost" size="lg">
                  <Link href="/login">이미 계정이 있어요</Link>
                </Button>
              </div>
            </div>
            <div
              className="flex justify-center animate-fade-in-up lg:justify-end"
              style={{ animationDelay: "120ms" }}
            >
              <ProductPreview />
            </div>
          </div>
        </section>

        {/* ── FEATURES ── */}
        <section
          id="features"
          className="py-[clamp(2.5rem,5vw,4rem)]"
          aria-labelledby="features-heading"
        >
          <div className="mx-auto grid max-w-280 items-start gap-6 px-4 sm:px-6 lg:grid-cols-[4fr_7fr] lg:gap-14">
            <div className="lg:sticky lg:top-24">
              <h2
                id="features-heading"
                className="mb-3 text-balance text-h2 font-extrabold"
              >
                만들고, 다듬고, 함께 써요
              </h2>
              <p className="text-balance text-fg-muted">
                일정을 만드는 데서 끝나지 않고, 나가기 전까지 필요한 것을
                담았어요.
              </p>
            </div>
            <ul>
              {features.map((f) => (
                <li
                  key={f.title}
                  className="grid grid-cols-[2.75rem_minmax(0,1fr)] gap-5 border-t-(length:--bw) border-border py-7 last:border-b-(length:--bw)"
                >
                  <span
                    className="inline-grid size-11 place-items-center rounded-md bg-brand-100 text-brand-700"
                    aria-hidden="true"
                  >
                    <f.icon className="size-5.5" />
                  </span>
                  <div className="min-w-0">
                    <h3 className="mb-1.5 text-[1.1875rem] font-extrabold">
                      {f.title}
                    </h3>
                    <p className="text-pretty text-fg-muted">{f.body}</p>
                  </div>
                </li>
              ))}
            </ul>
          </div>
        </section>

        {/* ── WORKFLOW ── */}
        <section
          id="workflow"
          className="bg-surface-2 py-[clamp(2.5rem,5vw,4rem)]"
          aria-labelledby="workflow-heading"
        >
          <div className="mx-auto grid max-w-280 items-start gap-8 px-4 sm:px-6 lg:grid-cols-[4fr_7fr] lg:gap-14">
            <div className="lg:sticky lg:top-24">
              <h2 id="workflow-heading" className="mb-3 text-balance text-h2 font-extrabold">
                세 단계면 끝나요
              </h2>
              <p className="text-balance text-fg-muted">
                말하고, 저장하고, 함께 다듬어요.
              </p>
            </div>
            <StepList steps={steps} />
          </div>
        </section>

        {/* ── PRICING ── */}
        <section
          id="pricing"
          className="py-[clamp(2.5rem,5vw,4rem)]"
          aria-labelledby="pricing-heading"
        >
          <div className="mx-auto grid max-w-280 items-start gap-8 px-4 sm:px-6 lg:grid-cols-[4fr_7fr] lg:gap-14">
            <div className="lg:sticky lg:top-24">
              <h2 id="pricing-heading" className="mb-3 text-balance text-h2 font-extrabold">
                기본은 무료, 함께 쓸 때만 유료예요
              </h2>
              <p className="text-balance text-fg-muted">
                혼자 쓰는 기능은 계속 무료예요.
              </p>
            </div>
            <SpecList rows={stats} />
          </div>
        </section>

        {/* ── CTA ── */}
        <section
          className="border-t-(length:--bw) border-border bg-surface-2 py-[clamp(2.5rem,5vw,4rem)]"
          aria-labelledby="cta-heading"
        >
          <div className="mx-auto grid max-w-280 justify-items-start gap-4 px-4 sm:px-6">
            <h2
              id="cta-heading"
              className="max-w-[14em] text-balance text-h1 font-extrabold"
            >
              이번 주말 코스, 한 줄로 시작해 봐요.
            </h2>
            <p className="max-w-[28em] text-balance text-fg-muted">
              가입하고 이메일 인증만 하면 바로 첫 일정을 만들 수 있어요.
            </p>
            <div className="mt-2 flex w-full flex-col gap-3 sm:w-auto sm:flex-row">
              <Button asChild size="lg">
                <Link href="/register">무료로 시작하기</Link>
              </Button>
              <Button asChild variant="ghost" size="lg">
                <Link href="/login">이미 계정이 있어요</Link>
              </Button>
            </div>
          </div>
        </section>
      </main>
    </div>
  );
}
