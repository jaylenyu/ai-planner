import { ScheduleList } from '@/components/plan/ScheduleList';
import type { PlanItem } from '../../lib/types';

/** 랜딩 히어로의 제품 미리보기. /plan 결과 화면(지도 + 일정 목록)과 같은 컴포넌트·토큰을 쓰는 표시 전용 예시다. */
const ITEMS: PlanItem[] = [
  { order: 1, name: '모노크롬 커피', lat: 0, lng: 0, type: 'cafe', time: '10:30 - 11:30', address: '서울 성동구 성수동', source: 'naver' },
  { order: 2, name: '성수 포토 스트리트', lat: 0, lng: 0, type: 'attraction', time: '11:50 - 12:40', address: '서울 성동구 성수동', source: 'naver', distanceFromPrev: 0.4 },
  { order: 3, name: '연무장 파스타바', lat: 0, lng: 0, type: 'food', time: '13:00 - 14:20', address: '서울 성동구 성수동', source: 'kakao', distanceFromPrev: 0.5 },
] as PlanItem[];

/** 100x100 좌표계의 핀 위치. 지도 SDK 없이 그리는 정적 경로다. */
const PINS = [
  { order: 1, x: 24, y: 66, color: 'var(--map-pin-cafe)' },
  { order: 2, x: 52, y: 48, color: 'var(--map-pin-attraction)' },
  { order: 3, x: 78, y: 32, color: 'var(--map-pin-food)' },
];

function StaticRouteMap() {
  const path = PINS.map((p) => `${p.x},${p.y}`).join(' ');
  return (
    <div className="relative aspect-[2/1] w-full overflow-hidden sm:aspect-square rounded-md border-(length:--bw) border-border bg-map-land">
      <svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" className="absolute inset-0 size-full" aria-hidden="true">
        <path d="M0 82 C 22 74, 40 90, 100 78 L100 100 L0 100 Z" fill="var(--map-water)" />
        <rect x="58" y="58" width="30" height="22" rx="5" fill="var(--map-park)" />
        <path d="M0 50 L100 36" stroke="var(--map-road)" strokeWidth="3.2" />
        <path d="M34 0 L46 100" stroke="var(--map-road)" strokeWidth="3.2" />
        <path d="M0 18 L100 10" stroke="var(--map-road)" strokeWidth="2" />
        <polyline points={path} fill="none" stroke="var(--map-ring)" strokeWidth="2.6" strokeLinejoin="round" strokeLinecap="round" />
        <polyline points={path} fill="none" stroke="var(--map-route)" strokeWidth="1.4" strokeLinejoin="round" strokeLinecap="round" />
        {PINS.map((p) => (
          <g key={p.order}>
            <circle cx={p.x} cy={p.y} r="5.2" fill={p.color} stroke="var(--map-ring)" strokeWidth="1.2" />
            <text x={p.x} y={p.y + 1.9} textAnchor="middle" fontSize="5.4" fontWeight="800" fill="var(--map-pin-fg)">
              {p.order}
            </text>
          </g>
        ))}
      </svg>
    </div>
  );
}

export function ProductPreview() {
  return (
    <div
      role="group"
      aria-label="AI가 만든 예시 일정 (성수 데이트)"
      className="w-full max-w-136 select-none rounded-lg border-(length:--bw) border-border bg-surface p-4 text-left shadow-pop sm:p-5"
    >
      <p className="mb-3 rounded-md border-(length:--bw) border-border bg-surface-2 px-3.5 py-2.5 text-[0.9375rem] font-bold text-balance">
        <small className="mb-0.5 block text-label font-bold text-fg-muted">이렇게 한 줄만 입력하면</small>
        &ldquo;이번 주말 성수에서 카페랑 맛집 가는 데이트&rdquo;
      </p>
      <div className="grid gap-4 sm:grid-cols-[minmax(0,11rem)_minmax(0,1fr)] sm:items-start">
        <StaticRouteMap />
        <div className="pointer-events-none min-w-0">
          <ScheduleList items={ITEMS} />
        </div>
      </div>
    </div>
  );
}
