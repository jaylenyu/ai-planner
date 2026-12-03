'use client';

import { useRef, useState } from 'react';
import { Coffee, Heart, Leaf, Map as MapIcon, Utensils, Zap, type LucideIcon } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Field, Textarea } from '@/components/ui/field';
import { RadioCardGroup } from '@/components/ui/radio-card';
import { PlanMode } from '../../lib/types';

interface PlanInputFormProps {
  onSubmit: (rawInput: string, mode: PlanMode) => void;
  loading: boolean;
  initialRawInput?: string;
  initialMode?: PlanMode;
}

const MODE_CONFIG: { mode: PlanMode; Icon: LucideIcon; label: string; desc: string }[] = [
  { mode: 'date', Icon: Heart, label: '데이트 코스', desc: '저녁 중심 · 3~4곳 · 짧은 동선' },
  { mode: 'trip', Icon: MapIcon, label: '당일치기 여행', desc: '하루 일정 · 4~6곳 · 알찬 동선' },
];

const EXAMPLES: { label: string; text: string; Icon: LucideIcon }[] = [
  { label: '강남 · 파스타와 영화', text: '강남에서 데이트할 건데, 저녁은 파스타 먹고 영화 보는 코스로 짜줘', Icon: Utensils },
  { label: '홍대 · 친구들과 하루', text: '홍대에서 친구 3명이 놀 건데, 맛집 1곳, 카페 1곳, 액티비티 1곳 포함해서 하루 코스 짜줘', Icon: Zap },
  { label: '이태원 · 저녁과 산책', text: '이태원에서 데이트할 건데, 저녁 맛집 1곳, 분위기 좋은 카페 1곳, 산책 코스까지 추천해줘', Icon: Heart },
  { label: '성수동 · 카페와 사진', text: '성수동에서 카페 2곳이랑 맛집 1곳 포함해서, 사진 찍기 좋은 코스로 짜줘', Icon: Coffee },
  { label: '여의도 · 벚꽃 산책', text: '여의도에서 벚꽃 산책하고 맛집 1곳 가는 코스 짜줘. 저녁 8시 전에 끝나게 해줘', Icon: Leaf },
];

const MAX_LENGTH = 500;

export function PlanInputForm({
  onSubmit,
  loading,
  initialRawInput,
  initialMode,
}: PlanInputFormProps) {
  const [rawInput, setRawInput] = useState(initialRawInput ?? '');
  const [mode, setMode] = useState<PlanMode>(initialMode ?? 'date');
  const textareaRef = useRef<HTMLTextAreaElement>(null);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!rawInput.trim()) return;
    onSubmit(rawInput.trim(), mode);
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      if (rawInput.trim()) {
        onSubmit(rawInput.trim(), mode);
      }
    }
  };

  // 생성 전·중·후에 크기와 배치가 바뀌지 않는다(결과 영역이 흔들리지 않게 한 가지 모양만 쓴다).
  return (
    <form
      onSubmit={handleSubmit}
      className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-5 lg:grid-cols-[minmax(0,21rem)_minmax(0,1fr)] lg:gap-10"
    >
      <div className="grid min-w-0 content-start gap-4">
        <div>
          <h1 className="text-h2 text-balance">
            오늘 하루, <span className="text-brand-700">어디로 갈까요?</span>
          </h1>
          <p className="mt-2 text-body-lg text-fg-muted">자연어 한마디면 AI가 완벽한 일정을 만들어드려요</p>
        </div>
        <RadioCardGroup
          legend="일정 종류"
          hideLegend
          name="plan-mode"
          value={mode}
          onValueChange={(v) => setMode(v as PlanMode)}
          columns={2}
          className="lg:[&>div]:grid-cols-1"
          options={MODE_CONFIG.map(({ mode: m, Icon, label, desc }) => ({
            value: m,
            label,
            description: desc,
            icon: <Icon aria-hidden="true" className="size-5" />,
            disabled: loading,
          }))}
        />
      </div>

      <div className="grid min-w-0 content-start gap-3">
        <Field
          label="일정 설명"
          help={
            <span className="flex justify-between gap-3">
              <span>{MAX_LENGTH}자 이내로 적어주세요</span>
              <span className="tnum">
                {rawInput.length} / {MAX_LENGTH}
              </span>
            </span>
          }
        >
          <Textarea
            ref={textareaRef}
            value={rawInput}
            onChange={(e) => setRawInput(e.target.value.slice(0, MAX_LENGTH))}
            onKeyDown={handleKeyDown}
            placeholder="어디서 무엇을 하고 싶은지 자유롭게 적어주세요..."
            rows={3}
            maxLength={MAX_LENGTH}
            disabled={loading}
            inputMode="text"
            className="min-h-24 resize-none"
          />
        </Field>

        <div className="min-w-0">
          <p className="mb-2 text-[0.9375rem] font-bold">예시로 시작하기</p>
          <ul className="flex list-none flex-wrap gap-2">
            {EXAMPLES.map(({ label, text, Icon }) => (
              <li key={label}>
                <button
                  type="button"
                  disabled={loading}
                  title={text}
                  onClick={() => {
                    setRawInput(text);
                    textareaRef.current?.focus();
                  }}
                  className="inline-flex min-h-9 cursor-pointer items-center gap-1.5 rounded-pill border-(length:--bw) border-border bg-surface px-3 text-caption font-bold transition-colors hover:border-border-strong hover:bg-surface-2 disabled:cursor-not-allowed disabled:text-fg-muted"
                >
                  <Icon aria-hidden="true" className="size-3.5 shrink-0 text-brand-700" />
                  {label}
                </button>
              </li>
            ))}
          </ul>
        </div>

        <Button
          type="submit"
          size="lg"
          className="w-full"
          disabled={!rawInput.trim() || loading}
          loading={loading}
        >
          {loading ? 'AI가 최적 일정을 짜는 중...' : '일정 만들기'}
        </Button>
      </div>
    </form>
  );
}
