import * as React from 'react';
import { Clock, MapPin, Sparkles } from 'lucide-react';

import { Timeline, TimelineHop, TimelineStop } from '@/components/ui/timeline';
import type { PlanItemType } from '@/components/ui/type-icon';

export interface DemoItem {
  time: string;
  name: string;
  type: PlanItemType;
}

interface DemoPanelProps {
  /** 입력 예시 문장 (읽기 전용 표시) */
  prompt: string;
  /** 입력 아래에 보여 줄 연동 요소 */
  notes: { icon: 'spark' | 'pin' | 'clock'; text: string }[];
  /** 결과 일정 설명 */
  caption: string;
  items: DemoItem[];
  /** 일정 사이 이동 구간 라벨 */
  hopLabel: string;
}

const noteIcon = { spark: Sparkles, pin: MapPin, clock: Clock } as const;

/** 랜딩 히어로의 "한 줄 입력 -> 생성된 일정" 2분할 예시. 입력 상자처럼 보이지만 입력할 수 없는 표시 전용이다. */
export function DemoPanel({ prompt, notes, caption, items, hopLabel }: DemoPanelProps) {
  return (
    <div
      role="group"
      aria-label="AI 일정 생성 예시"
      className="mt-[clamp(1.5rem,4vw,3rem)] grid w-full max-w-240 grid-cols-1 overflow-hidden rounded-t-lg border-(length:--bw) border-b-0 border-border bg-surface text-left shadow-pop md:grid-cols-[5fr_6fr]"
    >
      <div className="grid content-start gap-4 border-b-(length:--bw) border-border bg-surface-2 px-4 py-5 sm:p-7 md:border-r-(length:--bw) md:border-b-0">
        <p className="rounded-md border-(length:--bw) border-border-strong bg-surface px-4 py-3.5 text-[1.0625rem] leading-normal font-bold text-balance">
          <small className="mb-1.5 block text-label font-bold text-fg-muted">이렇게 한 줄만 입력하면</small>
          {prompt}
        </p>
        <ul className="grid gap-2">
          {notes.map((n) => {
            const Icon = noteIcon[n.icon];
            return (
              <li key={n.text} className="flex min-h-7 items-start gap-2 text-[0.875rem] text-fg-muted">
                <Icon aria-hidden="true" className="mt-0.5 size-4.5 shrink-0 text-brand-700" />
                {n.text}
              </li>
            );
          })}
        </ul>
        <p className="text-caption text-fg-muted">{caption}</p>
      </div>
      <div className="min-w-0 px-4 py-5 sm:p-7">
        <Timeline>
          {items.flatMap((item, i) => [
            <TimelineStop key={item.time} time={item.time} name={item.name} type={item.type} />,
            i < items.length - 1 ? <TimelineHop key={`hop-${item.time}`}>{hopLabel}</TimelineHop> : null,
          ])}
        </Timeline>
      </div>
    </div>
  );
}
