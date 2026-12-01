import { cookies } from "next/headers";
import { MONTHLY_AMOUNT_DISPLAY } from "@/config/billing";
import { redirect } from "next/navigation";
import Link from "next/link";
import {
  ArrowRight,
  CalendarCheck,
  Compass,
  MapIcon,
  MessageCircle,
  Sparkles,
  Timer,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { SectionLayout } from "@/components/custom/section-layout";
import { DemoPanel, type DemoItem } from "@/components/landing/demo-panel";
import { StepList } from "@/components/landing/step-list";
import { SpecList } from "@/components/landing/spec-list";

// ── Static data ────────────────────────────────────────────────────────────────

const features = [
  {
    title: "자연어 일정 생성",
    body: "한 줄 입력만 남기면 AI가 장소와 흐름을 읽고 바로 데이트 코스와 여행 일정을 제안합니다.",
    icon: MessageCircle,
  },
  {
    title: "시간 흐름 + 동선 최적화",
    body: "점심, 카페, 저녁, 산책 같은 흐름과 이동 시간을 함께 고려해 자연스러운 코스를 만듭니다.",
    icon: MapIcon,
  },
  {
    title: "보관함과 커플 공유",
    body: "저장한 일정을 보관함에서 관리하고, 커플 플랜으로 공유 일정과 메모를 함께 쓸 수 있습니다.",
    icon: Compass,
  },
];

const stats = [
  {
    label: "핵심 입력 방식",
    value: "1줄",
    detail: "자연어로 바로 시작",
  },
  { label: "기본 관리", value: "무료", detail: "보관함 · 카테고리 · 삭제" },
  {
    label: "공유 기능",
    value: MONTHLY_AMOUNT_DISPLAY,
    detail: "파트너 초대 · 메모 · 수정",
    paid: true,
  },
];

const steps = [
  {
    num: "01",
    label: "아이디어",
    title: "상황만 말하면 됩니다",
    description:
      '"이번 주말 홍대에서 6시간 데이트"처럼 한 줄만 남기면 AI가 자동으로 키워드를 추출하고 후보 장소를 탐색합니다.',
  },
  {
    num: "02",
    label: "다듬기",
    title: "보관함에 저장하고 다듬기",
    description:
      "생성된 일정은 보관함에 저장되고, 상세 페이지에서 카테고리 분류와 장소 추가·수정·삭제까지 이어서 할 수 있습니다.",
  },
  {
    num: "03",
    label: "공유",
    title: "파트너와 함께 관리하기",
    description:
      "구독을 활성화하면 커플 플랜을 만들고 파트너를 초대해 공유 일정과 메모를 함께 관리할 수 있습니다.",
  },
];

const previewItems: DemoItem[] = [
  { time: "11:00", name: "먼데이투선데이 브런치", type: "food" },
  { time: "13:00", name: "아트하우스 전시 관람", type: "attraction" },
  { time: "15:30", name: "뚝섬 한강 피크닉", type: "rest" },
  { time: "18:00", name: "루프탑 와인바", type: "food" },
];

const demoNotes = [
  { icon: "spark", text: "AI가 키워드를 추출하고 후보 장소를 탐색" },
  { icon: "pin", text: "NAVER 데이터 연동" },
  { icon: "clock", text: "시간표 자동 조정" },
] as const;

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
          <div className="mx-auto grid max-w-280 justify-items-center gap-6 px-4 pt-[clamp(3rem,7vw,5.5rem)] text-center sm:px-6">
            <p className="label-eyebrow uppercase animate-fade-in-up">
              AI itinerary platform
            </p>
            <h1
              id="hero-heading"
              className="max-w-[12em] text-balance font-extrabold animate-fade-in-up"
              style={{
                fontSize: "var(--font-size-display)",
                lineHeight: 1.15,
                letterSpacing: "-0.02em",
              }}
            >
              대화 한 번으로
              <br />
              <em className="not-italic text-brand-700">완벽한 코스</em>가<br />
              완성됩니다.
            </h1>
            <p className="max-w-[34em] text-balance text-lg leading-[1.7] text-fg-muted animate-fade-in-up">
              자연어 입력 → 일정 생성 → 보관함 정리 → 커플 플랜 공유까지 한번에.
              데이트 코스와 당일치기 여행을 더 빠르게 정리할 수 있습니다.
            </p>
            <div className="flex w-full flex-col justify-center gap-3 sm:w-auto sm:flex-row animate-fade-in-up">
              <Button asChild size="lg">
                <Link href="/register">
                  지금 무료 체험
                  <ArrowRight className="size-4.5" aria-hidden="true" />
                </Link>
              </Button>
              <Button asChild variant="ghost" size="lg">
                <Link href="/login">로그인하고 시작하기</Link>
              </Button>
            </div>
            <div
              className="w-full animate-fade-in-up"
              style={{ animationDelay: "120ms" }}
            >
              <div className="flex w-full justify-center">
                <DemoPanel
                  prompt={'"이번 주말 홍대에서 6시간 데이트"'}
                  notes={[...demoNotes]}
                  caption="아래는 DatePlanner가 자동 생성한 예시 일정입니다 (이번 주 토요일 · 성수 데이트)"
                  items={previewItems}
                  hopLabel="이동"
                />
              </div>
            </div>
          </div>
        </section>

        {/* ── HINTS ── */}
        <div className="border-b-(length:--bw) border-border bg-surface">
          <ul className="mx-auto flex max-w-280 flex-wrap justify-center gap-x-7 gap-y-2 px-4 py-5 text-[0.875rem] font-medium text-fg-muted sm:px-6">
            <li className="flex min-h-7 items-center gap-2">
              <Sparkles className="size-4.5 text-brand-700" aria-hidden="true" />
              맞춤 취향 분석
            </li>
            <li className="flex min-h-7 items-center gap-2">
              <Timer className="size-4.5 text-brand-700" aria-hidden="true" />
              동선 시간 계산
            </li>
            <li className="flex min-h-7 items-center gap-2">
              <CalendarCheck
                className="size-4.5 text-brand-700"
                aria-hidden="true"
              />
              캘린더 연동
            </li>
          </ul>
        </div>

        {/* ── FEATURES ── */}
        <section
          id="features"
          className="py-[clamp(3.5rem,6vw,6rem)]"
          aria-labelledby="features-heading"
        >
          <div className="mx-auto grid max-w-280 items-start gap-6 px-4 sm:px-6 lg:grid-cols-[4fr_7fr] lg:gap-14">
            <div className="lg:sticky lg:top-24">
              <p className="label-eyebrow mb-3 uppercase">Features</p>
              <h2
                id="features-heading"
                className="mb-3 text-balance font-extrabold"
                style={{
                  fontSize: "var(--font-size-h2)",
                  lineHeight: 1.3,
                  letterSpacing: "-0.01em",
                }}
              >
                알고 보면 더 편리한 디테일
              </h2>
              <p className="text-balance text-fg-muted">
                일정 생성부터 실행까지 필요한 순간마다 세심한 인터랙션을
                제공합니다.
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
        <SectionLayout
          id="workflow"
          background="alt"
          eyebrow="Workflow"
          heading="세밀한 단계별 경험"
          subheading="아이디어, 다듬기, 공유 — 3단계로 끝나요."
        >
          <div className="mx-auto max-w-[55rem]">
            <StepList steps={steps} />
          </div>
        </SectionLayout>

        {/* ── NUMBERS ── */}
        <SectionLayout
          background="white"
          eyebrow="By the numbers"
          heading="숫자로 보는 DatePlanner"
        >
          <div className="mx-auto max-w-[55rem]">
            <SpecList rows={stats} />
          </div>
        </SectionLayout>

        {/* ── CTA ── */}
        <section
          className="border-t-(length:--bw) border-border py-[clamp(3.5rem,6vw,6rem)]"
          aria-labelledby="cta-heading"
        >
          <div className="mx-auto grid max-w-190 justify-items-center gap-4 px-4 text-center sm:px-6">
            <p className="label-eyebrow uppercase">Ready?</p>
            <h2
              id="cta-heading"
              className="text-balance font-extrabold"
              style={{
                fontSize: "var(--font-size-h1)",
                lineHeight: 1.25,
              }}
            >
              지금 바로 DatePlanner로 플랜을 세워보세요.
            </h2>
            <p className="max-w-[28em] text-balance text-fg-muted">
              회원가입 후 30초면 이메일 인증이 끝나고, 첫 번째 일정이 자동으로
              채워집니다.
            </p>
            <div className="mt-2 flex w-full flex-col justify-center gap-3 sm:flex-row">
              <Button asChild size="lg">
                <Link href="/register">무료 회원가입</Link>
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
