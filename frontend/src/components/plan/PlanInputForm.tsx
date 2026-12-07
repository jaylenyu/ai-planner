'use client';

import { useRef, useState } from 'react';
import { Heart, Map as MapIcon, type LucideIcon } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/field';
import { PlanMode } from '../../lib/types';

interface PlanInputFormProps {
  onSubmit: (rawInput: string, mode: PlanMode) => void;
  loading: boolean;
  initialRawInput?: string;
  initialMode?: PlanMode;
}

const MODE_CONFIG: { mode: PlanMode; Icon: LucideIcon; label: string; desc: string }[] = [
  { mode: 'date', Icon: Heart, label: '데이트', desc: '데이트 코스: 저녁 중심 · 3~4곳 · 짧은 동선' },
  { mode: 'trip', Icon: MapIcon, label: '당일치기', desc: '당일치기 여행: 하루 일정 · 4~6곳 · 알찬 동선' },
];

const EXAMPLES: { label: string; text: string }[] = [
  { label: '강남 · 파스타와 영화', text: '강남에서 데이트할 건데, 저녁은 파스타 먹고 영화 보는 코스로 짜줘' },
  { label: '홍대 · 친구들과 하루', text: '홍대에서 친구 3명이 놀 건데, 맛집 1곳, 카페 1곳, 액티비티 1곳 포함해서 하루 코스 짜줘' },
  { label: '이태원 · 저녁과 산책', text: '이태원에서 데이트할 건데, 저녁 맛집 1곳, 분위기 좋은 카페 1곳, 산책 코스까지 추천해줘' },
  { label: '성수동 · 카페와 사진', text: '성수동에서 카페 2곳이랑 맛집 1곳 포함해서, 사진 찍기 좋은 코스로 짜줘' },
  { label: '여의도 · 벚꽃 산책', text: '여의도에서 벚꽃 산책하고 맛집 1곳 가는 코스 짜줘. 저녁 8시 전에 끝나게 해줘' },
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

  const modeDesc = MODE_CONFIG.find((m) => m.mode === mode)?.desc;

  // 생성 전·중·후에 크기와 배치가 바뀌지 않는다(결과 영역이 흔들리지 않게 한 가지 모양만 쓴다).
  return (
    <form onSubmit={handleSubmit} className="grid min-w-0 gap-3">
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <h1 className="text-h3 text-balance">
          오늘 하루, <span className="text-brand-700">어디로 갈까요?</span>
        </h1>
        <div
          role="radiogroup"
          aria-label="일정 종류"
          className="inline-flex gap-0.5 rounded-sm border-(length:--bw) border-border bg-surface-2 p-0.5"
        >
          {MODE_CONFIG.map(({ mode: m, Icon, label }) => (
            <label
              key={m}
              className="inline-flex min-h-8 cursor-pointer items-center gap-1.5 rounded-xs px-3 text-caption font-bold text-fg-muted transition-colors duration-(--dur-fast) has-checked:bg-brand-600 has-checked:text-on-brand has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-focus has-disabled:cursor-not-allowed has-disabled:opacity-60"
            >
              <input
                type="radio"
                name="plan-mode"
                value={m}
                checked={mode === m}
                disabled={loading}
                onChange={() => setMode(m)}
                className="sr-only"
              />
              <Icon aria-hidden="true" className="size-3.5" />
              {label}
            </label>
          ))}
        </div>
      </div>

      <Textarea
        ref={textareaRef}
        aria-label="일정 설명"
        value={rawInput}
        onChange={(e) => setRawInput(e.target.value.slice(0, MAX_LENGTH))}
        onKeyDown={handleKeyDown}
        placeholder="어디서 무엇을 하고 싶은지 자유롭게 적어주세요..."
        rows={2}
        maxLength={MAX_LENGTH}
        disabled={loading}
        inputMode="text"
        className="min-h-20 resize-none"
      />

      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1 text-caption text-fg-muted">
        <span>{modeDesc}</span>
        <span className="tnum">
          {rawInput.length} / {MAX_LENGTH}
        </span>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <ul className="flex min-w-0 list-none flex-wrap items-center gap-1.5" aria-label="예시로 시작하기">
          {EXAMPLES.map(({ label, text }) => (
            <li key={label}>
              <button
                type="button"
                disabled={loading}
                title={text}
                onClick={() => {
                  setRawInput(text);
                  textareaRef.current?.focus();
                }}
                className="inline-flex min-h-8 cursor-pointer items-center rounded-pill border-(length:--bw) border-border bg-surface px-2.5 text-caption font-semibold text-fg-muted transition-colors hover:border-border-strong hover:bg-surface-2 hover:text-fg disabled:cursor-not-allowed disabled:opacity-60"
              >
                {label}
              </button>
            </li>
          ))}
        </ul>
        <Button type="submit" className="max-sm:w-full" disabled={!rawInput.trim() || loading} loading={loading}>
          {loading ? 'AI가 일정을 짜는 중...' : '일정 만들기'}
        </Button>
      </div>
    </form>
  );
}
