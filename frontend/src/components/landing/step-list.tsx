import * as React from 'react';

export interface StepItem {
  num: string;
  label: string;
  title: string;
  description: string;
}

/**
 * 세로 단계 목록. 순서가 정보라서 번호를 쓰고, 단계를 모두 펼쳐 보인다.
 * ui/Stepper 는 "현재 단계"를 표시하는 진행 표시줄이라 의미가 달라 따로 둔다.
 */
export function StepList({ steps }: { steps: StepItem[] }) {
  return (
    <ol className="grid">
      {steps.map((s) => (
        <li
          key={s.num}
          className="relative grid grid-cols-[2.75rem_minmax(0,1fr)] gap-5 pb-9 last:pb-0 not-last:before:absolute not-last:before:top-12 not-last:before:bottom-1 not-last:before:left-5.25 not-last:before:w-0.5 not-last:before:bg-border not-last:before:content-['']"
        >
          <span
            aria-hidden="true"
            className="tnum grid size-11 place-items-center rounded-full bg-brand-100 text-[0.9375rem] font-extrabold text-brand-700"
          >
            {s.num}
          </span>
          <div className="min-w-0">
            <p className="mb-0.5 text-label font-bold tracking-[0.06em] text-fg-muted">{s.label}</p>
            <h3 className="mb-1.5 text-[1.1875rem] font-extrabold">{s.title}</h3>
            <p className="max-w-[40em] text-pretty text-fg-muted">{s.description}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}
