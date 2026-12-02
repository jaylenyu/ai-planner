'use client';

import { useRef, useState } from 'react';
import { Coffee, Heart, Leaf, Map as MapIcon, Utensils, Zap, type LucideIcon } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Field, Textarea } from '@/components/ui/field';
import { RadioCardGroup } from '@/components/ui/radio-card';
import { cn } from '@/lib/utils';
import { PlanMode } from '../../lib/types';

interface PlanInputFormProps {
  onSubmit: (rawInput: string, mode: PlanMode) => void;
  loading: boolean;
  initialRawInput?: string;
  initialMode?: PlanMode;
  /** 생성을 시작한 뒤에는 한 줄 입력 바로 줄어든다(입력 상태는 그대로 유지). */
  compact?: boolean;
}

const MODE_CONFIG: { mode: PlanMode; Icon: LucideIcon; label: string; desc: string }[] = [
  { mode: 'date', Icon: Heart, label: '데이트 코스', desc: '저녁 중심 · 3~4곳 · 짧은 동선' },
  { mode: 'trip', Icon: MapIcon, label: '당일치기 여행', desc: '하루 일정 · 4~6곳 · 알찬 동선' },
];

const EXAMPLES: { text: string; Icon: LucideIcon }[] = [
  { text: '강남에서 데이트할 건데, 저녁은 파스타 먹고 영화 보는 코스로 짜줘', Icon: Utensils },
  { text: '홍대에서 친구 3명이 놀 건데, 맛집 1곳, 카페 1곳, 액티비티 1곳 포함해서 하루 코스 짜줘', Icon: Zap },
  { text: '이태원에서 데이트할 건데, 저녁 맛집 1곳, 분위기 좋은 카페 1곳, 산책 코스까지 추천해줘', Icon: Heart },
  { text: '성수동에서 카페 2곳이랑 맛집 1곳 포함해서, 사진 찍기 좋은 코스로 짜줘', Icon: Coffee },
  { text: '여의도에서 벚꽃 산책하고 맛집 1곳 가는 코스 짜줘. 저녁 8시 전에 끝나게 해줘', Icon: Leaf },
];

const MAX_LENGTH = 500;

export function PlanInputForm({
  onSubmit,
  loading,
  initialRawInput,
  initialMode,
  compact = false,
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

  // 같은 DOM 위치를 유지한 채 클래스만 바꿔서, 생성 시작 후 한 줄 바로 줄어들어도 텍스트 영역의 포커스가 유지된다.
  return (
    <form
      onSubmit={handleSubmit}
      className={cn(
        'grid min-w-0 grid-cols-[minmax(0,1fr)]',
        compact
          ? 'gap-3 lg:grid-cols-[auto_minmax(0,1fr)_auto] lg:items-center'
          : 'gap-6 lg:grid-cols-[minmax(0,21rem)_minmax(0,1fr)] lg:gap-10',
      )}
    >
      <div className="grid min-w-0 content-start gap-5">
        {compact ? null : (
          <div>
            <h1 className="text-h2 text-balance">
              오늘 하루, <span className="text-brand-700">어디로 갈까요?</span>
            </h1>
            <p className="mt-2 text-body-lg text-fg-muted">자연어 한마디면 AI가 완벽한 일정을 만들어드려요</p>
          </div>
        )}
        <RadioCardGroup
          legend="일정 종류"
          hideLegend
          name="plan-mode"
          value={mode}
          onValueChange={(v) => setMode(v as PlanMode)}
          columns={2}
          className={compact ? undefined : 'lg:[&>div]:grid-cols-1'}
          options={MODE_CONFIG.map(({ mode: m, Icon, label, desc }) => ({
            value: m,
            label,
            description: compact ? undefined : desc,
            icon: <Icon aria-hidden="true" className="size-5" />,
            disabled: loading,
          }))}
        />
      </div>

      <div className={cn('min-w-0', compact ? 'contents' : 'grid content-start gap-4')}>
        <Field
          label={<span className={compact ? 'sr-only' : undefined}>일정 설명</span>}
          help={
            compact ? undefined : (
              <span className="flex justify-between gap-3">
                <span>{MAX_LENGTH}자 이내로 적어주세요</span>
                <span className="tnum">
                  {rawInput.length} / {MAX_LENGTH}
                </span>
              </span>
            )
          }
        >
          <Textarea
            ref={textareaRef}
            value={rawInput}
            onChange={(e) => setRawInput(e.target.value.slice(0, MAX_LENGTH))}
            onKeyDown={handleKeyDown}
            placeholder="어디서 무엇을 하고 싶은지 자유롭게 적어주세요..."
            rows={compact ? 1 : 5}
            maxLength={MAX_LENGTH}
            disabled={loading}
            inputMode="text"
            className={cn(
              'resize-none',
              compact ? 'max-h-32 min-h-(--ctl-md) field-sizing-content py-2' : 'min-h-36',
            )}
          />
        </Field>

        {compact ? null : (
          <div className="min-w-0">
            <p className="mb-2 text-[0.9375rem] font-bold">예시로 시작하기</p>
            <ul className="-mx-4 flex snap-x list-none gap-2 overflow-x-auto px-4 pb-1 lg:mx-0 lg:grid lg:overflow-visible lg:px-0">
              {EXAMPLES.map(({ text, Icon }) => (
                <li key={text} className="w-[78%] shrink-0 snap-start sm:w-[55%] lg:w-auto">
                  <button
                    type="button"
                    disabled={loading}
                    onClick={() => {
                      setRawInput(text);
                      textareaRef.current?.focus();
                    }}
                    className="flex min-h-11 w-full cursor-pointer items-start gap-2.5 rounded-md border-(length:--bw) border-border bg-surface px-3.5 py-2.5 text-left text-caption leading-snug transition-colors hover:border-border-strong hover:bg-surface-2 disabled:cursor-not-allowed disabled:text-fg-muted"
                  >
                    <Icon aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-brand-700" />
                    <span>{text}</span>
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}

        <Button
          type="submit"
          size="lg"
          className={compact ? 'w-full lg:w-auto' : 'w-full'}
          disabled={!rawInput.trim() || loading}
          loading={loading}
        >
          {loading ? 'AI가 최적 일정을 짜는 중...' : '일정 만들기'}
        </Button>
      </div>
    </form>
  );
}
