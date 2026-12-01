'use client';

/** recharts 툴팁 공용 박스. 색은 토큰이라 라이트/다크에서 같이 바뀐다. */
export function ChartTooltipBox({ title, lines }: { title?: string; lines: string[] }) {
  return (
    <div className="rounded-md border-(length:--bw) border-border-strong bg-surface px-3 py-2 text-cell text-fg shadow-pop">
      {title ? <p className="mb-1 font-bold">{title}</p> : null}
      {lines.map((line) => (
        <p key={line} className="tnum text-fg-muted">
          {line}
        </p>
      ))}
    </div>
  );
}

/** 축 눈금 공통 속성. 색은 --chart-axis. */
export const chartTick = { fontSize: 12, fill: 'var(--chart-axis)' } as const;
