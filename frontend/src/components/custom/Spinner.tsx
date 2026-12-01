import { Spinner as UiSpinner } from '@/components/ui/spinner';

// 호환 래퍼: ui/spinner 로 위임한다. 단독으로 쓰이므로 상태 이름("불러오는 중")을 붙인다.
export function Spinner({ size = 'md' }: { size?: 'sm' | 'md' | 'lg' }) {
  const sizes = { sm: 'size-5', md: 'size-8', lg: 'size-12' };
  return <UiSpinner label="불러오는 중" className={`${sizes[size]} text-brand-600`} />;
}
