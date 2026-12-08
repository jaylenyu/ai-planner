'use client';

import { useEffect, useRef, useState } from 'react';
import { ChevronDown, ChevronUp, Maximize2, Minimize2, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Chip } from '@/components/ui/badge';
import { TYPE_META, type PlanItemType } from '@/components/ui/type-icon';
import { cn } from '@/lib/utils';
import type { PlanItem } from '../../lib/types';

interface MapViewProps {
  items: PlanItem[];
  polyline: [number, number][];
  /** 목록과 지도가 함께 쓰는 선택 상태 */
  selectedOrder: number | null;
  onSelect: (order: number | null) => void;
}

declare global {
  interface Window {
    naver: {
      maps: {
        Map: new (el: HTMLElement | string, opts: object) => NaverMap;
        LatLng: new (lat: number, lng: number) => NaverLatLng;
        LatLngBounds: new (
          sw?: NaverLatLng,
          ne?: NaverLatLng,
        ) => NaverLatLngBounds;
        Marker: new (opts: object) => NaverMarker;
        Polyline: new (opts: object) => void;
        InfoWindow: new (opts: object) => NaverInfoWindow;
        Size: new (w: number, h: number) => object;
        Point: new (x: number, y: number) => object;
        MarkerImage: new (url: string, size: object, opts?: object) => object;
        Event: {
          addListener: (target: object, event: string, handler: () => void) => void;
        };
      };
    };
    navermap_authFailure: () => void;
  }
}

interface NaverMap {
  setCenter(latlng: NaverLatLng): void;
  panTo(latlng: NaverLatLng): void;
  fitBounds(bounds: object, margin?: object): void;
  autoResize?: () => void;
}
interface NaverLatLng {
  lat(): number;
  lng(): number;
}
interface NaverLatLngBounds {
  extend(latlng: NaverLatLng): NaverLatLngBounds;
}
interface NaverMarker {
  getPosition(): NaverLatLng;
}
interface NaverInfoWindow {
  open(map: NaverMap, marker: NaverMarker): void;
  close(): void;
  getMap(): NaverMap | null;
  setContent(content: string | HTMLElement): void;
}

const PIN_TYPES = ['food', 'cafe', 'activity', 'attraction', 'rest'] as const;
const pinType = (type: string): PlanItemType => ((PIN_TYPES as readonly string[]).includes(type) ? (type as PlanItemType) : 'activity');
const pinColor = (type: string) => `var(--map-pin-${pinType(type)})`;
const PIN_SHADOW = '0 2px 6px rgba(0,0,0,0.3)';

/** 문자열 HTML 을 쓰지 않는다. 장소명/주소/시간은 전부 textContent 로 넣어 스크립트가 실행되지 않게 한다. */
function createPin(item: PlanItem, selected: boolean): HTMLElement {
  const el = document.createElement('div');
  el.textContent = String(item.order);
  el.style.cssText = [
    `background:${pinColor(item.type)}`,
    'color:var(--map-pin-fg)',
    'border-radius:50%',
    'width:32px',
    'height:32px',
    'display:flex',
    'align-items:center',
    'justify-content:center',
    'font-weight:800',
    'font-size:13px',
    'border:2px solid var(--map-ring)',
    'cursor:pointer',
    'transition:transform 150ms var(--ease-out),box-shadow 150ms var(--ease-out)',
  ].join(';');
  stylePin(el, selected);
  return el;
}

function stylePin(el: HTMLElement, selected: boolean) {
  el.style.boxShadow = selected ? `0 0 0 3px var(--map-sel), ${PIN_SHADOW}` : PIN_SHADOW;
  el.style.transform = selected ? 'scale(1.15)' : 'none';
}

function createInfo(item: PlanItem, onClose: () => void): HTMLElement {
  const card = document.createElement('div');
  card.style.cssText =
    'position:relative;min-width:180px;max-width:240px;padding:12px 44px 12px 14px;border-radius:12px;background:var(--surface);color:var(--fg);border:1px solid var(--border);box-shadow:0 6px 18px rgba(0,0,0,0.2);font-family:inherit;';
  const type = pinType(item.type);
  const label = document.createElement('p');
  label.textContent = TYPE_META[type].label;
  label.style.cssText = `margin:0 0 4px;font-size:12px;font-weight:800;color:var(--type-${type})`;
  const name = document.createElement('p');
  name.textContent = item.name;
  name.style.cssText = 'margin:0 0 4px;font-size:15px;font-weight:800;line-height:1.3;word-break:keep-all';
  const time = document.createElement('p');
  time.textContent = item.time;
  time.style.cssText = 'margin:0 0 2px;font-size:13px;font-weight:700;color:var(--brand-700)';
  const addr = document.createElement('p');
  addr.textContent = item.address;
  addr.style.cssText = 'margin:0;font-size:12px;color:var(--fg-muted)';
  const close = document.createElement('button');
  close.type = 'button';
  close.textContent = '×';
  close.setAttribute('aria-label', '닫기');
  close.style.cssText =
    'position:absolute;top:0;right:0;width:44px;height:44px;border:0;background:transparent;color:var(--fg-muted);font-size:22px;line-height:1;cursor:pointer';
  close.addEventListener('click', onClose);
  card.append(label, name, time, addr, close);
  return card;
}

/** SDK 스크립트가 이 시간 안에 안 뜨면 실패로 본다. */
const SDK_WAIT_MS = 10_000;

const token = (name: string) => getComputedStyle(document.documentElement).getPropertyValue(name).trim();

export function MapView({ items, polyline, selectedOrder, onSelect }: MapViewProps) {
  const mapRef = useRef<HTMLDivElement>(null);
  const mapInstanceRef = useRef<NaverMap | null>(null);
  const applySelectionRef = useRef<(order: number | null) => void>(() => {});
  const selectedRef = useRef(selectedOrder);
  const onSelectRef = useRef(onSelect);
  const [collapsed, setCollapsed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  // SDK 인증 실패·로드 실패·초기화 예외 시 단순 경로도로 대체한다(에러 화면으로 빠지지 않게).
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    selectedRef.current = selectedOrder;
    onSelectRef.current = onSelect;
    applySelectionRef.current(selectedOrder);
  }, [selectedOrder, onSelect]);

  useEffect(() => {
    // 인증 실패 핸들러 (문서 권장)
    window.navermap_authFailure = () => {
      console.error('Naver Maps 인증 실패: ncpKeyId와 웹 서비스 URL을 확인하세요.');
      setFailed(true);
    };
  }, []);

  useEffect(() => {
    if (!mapRef.current || items.length === 0) return;

    const initMap = () => {
      if (!window.naver?.maps || !mapRef.current) return;
      try {
        buildMap();
      } catch (error) {
        console.error('Naver Maps 초기화 실패', error);
        setFailed(true);
      }
    };

    const buildMap = () => {
      if (!window.naver?.maps || !mapRef.current) return;

      const center = new window.naver.maps.LatLng(items[0].lat, items[0].lng);
      // 문서 기준: 컨테이너 element와 옵션 객체 전달
      const map = new window.naver.maps.Map(mapRef.current, {
        center,
        zoom: 15,
      });
      mapInstanceRef.current = map;

      // InfoWindow (공유 인스턴스 — 하나만 열림). 기본 말풍선은 끄고 자체 카드를 쓴다.
      const infoWindow = new window.naver.maps.InfoWindow({
        backgroundColor: 'transparent',
        borderWidth: 0,
        disableAnchor: true,
        pixelOffset: new window.naver.maps.Point(0, -8),
      });

      const markers = new Map<number, { marker: NaverMarker; el: HTMLElement; item: PlanItem }>();
      items.forEach((item) => {
        const el = createPin(item, false);
        const marker = new window.naver.maps.Marker({
          position: new window.naver.maps.LatLng(item.lat, item.lng),
          map,
          icon: { content: el, anchor: new window.naver.maps.Point(16, 16) },
          title: item.name,
        });
        markers.set(item.order, { marker, el, item });
        window.naver.maps.Event.addListener(marker, 'click', () => {
          onSelectRef.current(selectedRef.current === item.order ? null : item.order);
        });
      });

      applySelectionRef.current = (order) => {
        markers.forEach(({ el }, key) => stylePin(el, key === order));
        const target = order === null ? undefined : markers.get(order);
        if (!target) {
          infoWindow.close();
          return;
        }
        infoWindow.setContent(createInfo(target.item, () => onSelectRef.current(null)));
        infoWindow.open(map, target.marker);
        map.panTo(target.marker.getPosition());
      };

      // 폴리라인: 흰 외곽선 + 브랜드 경로선(토큰 값을 읽어서 쓴다. 지도 SDK 는 CSS 변수를 못 읽는다)
      if (polyline.length > 1) {
        const path = polyline.map(([lat, lng]) => new window.naver.maps.LatLng(lat, lng));
        new window.naver.maps.Polyline({ path, map, strokeColor: token('--map-ring'), strokeWeight: 7, strokeOpacity: 1 });
        new window.naver.maps.Polyline({
          path,
          map,
          strokeColor: token('--map-route'),
          strokeWeight: 4,
          strokeOpacity: 1,
          strokeStyle: 'solid',
        });
      }

      const bounds = new window.naver.maps.LatLngBounds();
      items.forEach((item) => {
        bounds.extend(new window.naver.maps.LatLng(item.lat, item.lng));
      });
      polyline.forEach(([lat, lng]) => {
        bounds.extend(new window.naver.maps.LatLng(lat, lng));
      });
      map.fitBounds(bounds);
      applySelectionRef.current(selectedRef.current);
    };

    if (window.naver?.maps) {
      initMap();
    } else {
      // Naver Maps SDK가 아직 로드 안된 경우 대기
      const startedAt = Date.now();
      const interval = setInterval(() => {
        if (window.naver?.maps) {
          clearInterval(interval);
          initMap();
        } else if (Date.now() - startedAt > SDK_WAIT_MS) {
          clearInterval(interval);
          setFailed(true);
        }
      }, 200);
      return () => clearInterval(interval);
    }
  }, [items, polyline]);

  // 접기/크게 보기로 컨테이너 크기가 바뀌면 지도에 알린다.
  useEffect(() => {
    const el = mapRef.current;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(() => mapInstanceRef.current?.autoResize?.());
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  // 지도 컨테이너는 size-full 로 크기를 명시한다. SDK 가 컨테이너에 position: relative 를 직접 지정해 absolute inset-0 은 무시되고 높이가 0 이 된다.
  const hasNaverKey = !!process.env.NEXT_PUBLIC_NAVER_MAP_CLIENT_ID;
  const selectedItem = items.find((i) => i.order === selectedOrder) ?? null;

  return (
    <section aria-label="경로 지도" className="grid min-w-0 animate-fade-in gap-2">
      <div className="flex items-center justify-between gap-2 lg:hidden">
        <p className="text-caption font-bold text-fg-muted">경로 · {items.length}개 장소</p>
        <div className="flex gap-2">
          <Button type="button" variant="ghost" size="sm" aria-expanded={!collapsed} onClick={() => setCollapsed((v) => !v)}>
            {collapsed ? <ChevronDown aria-hidden="true" className="size-4" /> : <ChevronUp aria-hidden="true" className="size-4" />}
            {collapsed ? '지도 펼치기' : '지도 접기'}
          </Button>
          {collapsed ? null : (
            <Button type="button" variant="ghost" size="sm" aria-pressed={expanded} onClick={() => setExpanded((v) => !v)}>
              {expanded ? <Minimize2 aria-hidden="true" className="size-4" /> : <Maximize2 aria-hidden="true" className="size-4" />}
              {expanded ? '작게' : '크게'}
            </Button>
          )}
        </div>
      </div>
      <div
        className={cn(
          'relative overflow-hidden rounded-lg border-(length:--bw) border-border bg-map-land lg:block lg:aspect-square',
          collapsed ? 'hidden' : expanded ? 'h-[70dvh] lg:h-auto' : 'aspect-square',
        )}
      >
        {hasNaverKey && !failed ? (
          <div ref={mapRef} id="naver-map" className="size-full" />
        ) : (
          <MapFallback items={items} polyline={polyline} selectedOrder={selectedOrder} onSelect={onSelect} selectedItem={selectedItem} />
        )}
      </div>
    </section>
  );
}

/** 지도 SDK 키가 없을 때(개발/장애) 쓰는 단순 경로도. 같은 선택 상태를 쓴다. */
function MapFallback({
  items,
  polyline,
  selectedOrder,
  onSelect,
  selectedItem,
}: MapViewProps & { selectedItem: PlanItem | null }) {
  const pts = [...items.map((i) => [i.lat, i.lng]), ...polyline];
  const lats = pts.map((p) => p[0]);
  const lngs = pts.map((p) => p[1]);
  const minLat = Math.min(...lats);
  const minLng = Math.min(...lngs);
  const spanLat = Math.max(Math.max(...lats) - minLat, 1e-4);
  const spanLng = Math.max(Math.max(...lngs) - minLng, 1e-4);
  const x = (lng: number) => 10 + ((lng - minLng) / spanLng) * 80;
  const y = (lat: number) => 90 - ((lat - minLat) / spanLat) * 80;
  const line = (polyline.length > 1 ? polyline : items.map((i) => [i.lat, i.lng])).map(([la, ln]) => `${x(ln)},${y(la)}`).join(' ');

  return (
    <>
      <svg viewBox="0 0 100 100" preserveAspectRatio="xMidYMid meet" className="absolute inset-0 size-full overflow-visible">
        <rect x="-400" y="92" width="900" height="400" className="fill-map-water" />
        <ellipse cx="76" cy="26" rx="16" ry="11" className="fill-map-park" />
        <polyline points={line} fill="none" strokeLinejoin="round" strokeLinecap="round" className="stroke-map-road" strokeWidth="2.6" />
        <polyline points={line} fill="none" strokeLinejoin="round" strokeLinecap="round" stroke="var(--map-route)" strokeWidth="1.2" />
        {items.map((item) => {
          const selected = item.order === selectedOrder;
          return (
            <g
              key={item.order}
              role="button"
              tabIndex={0}
              aria-pressed={selected}
              aria-label={`${item.order}번 ${item.name}`}
              className="cursor-pointer outline-none [&:focus-visible>circle:first-child]:stroke-focus"
              onClick={() => onSelect(selected ? null : item.order)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                  e.preventDefault();
                  onSelect(selected ? null : item.order);
                }
              }}
            >
              <circle cx={x(item.lng)} cy={y(item.lat)} r="8" fill="transparent" strokeWidth="0.6" />
              <circle
                cx={x(item.lng)}
                cy={y(item.lat)}
                r="3.4"
                fill={pinColor(item.type)}
                stroke={selected ? 'var(--map-sel)' : 'var(--map-ring)'}
                strokeWidth={selected ? 1.2 : 0.7}
              />
              <text x={x(item.lng)} y={y(item.lat) + 1.3} textAnchor="middle" fontSize="3.4" fontWeight="800" fill="var(--map-pin-fg)">
                {item.order}
              </text>
            </g>
          );
        })}
      </svg>
      <p className="absolute bottom-2 left-3 rounded-sm bg-surface/90 px-2 py-0.5 text-label text-fg-muted">
        지도 서비스를 불러올 수 없어 간단한 경로로 보여드려요
      </p>
      {selectedItem ? (
        <div className="absolute top-3 left-3 max-w-[16rem] rounded-md border-(length:--bw) border-border bg-surface p-3 pr-11 text-fg shadow-pop">
          <Chip type={pinType(selectedItem.type)} />
          <p className="mt-1.5 text-[0.9375rem] font-extrabold text-balance">{selectedItem.name}</p>
          <p className="text-caption font-bold text-brand-700">{selectedItem.time}</p>
          <p className="text-label text-fg-muted">{selectedItem.address}</p>
          <button
            type="button"
            onClick={() => onSelect(null)}
            aria-label="닫기"
            className="absolute top-0 right-0 grid size-11 cursor-pointer place-items-center text-fg-muted hover:text-fg"
          >
            <X aria-hidden="true" className="size-5" />
          </button>
        </div>
      ) : null}
    </>
  );
}
