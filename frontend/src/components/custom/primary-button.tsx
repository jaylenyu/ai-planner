import * as React from 'react';
import { Button } from '@/components/ui/button';

/**
 * 호환 래퍼: 기존 사용처(props)를 유지한 채 ui/button 으로 위임한다. 새 코드는 ui/button 을 직접 쓴다.
 * brand -> primary, outline -> ghost, ghost-dark 는 브랜드 채움 위에서 쓰는 반투명 버튼(랜딩 CTA, 3b 에서 정리).
 */
interface PrimaryButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  size?: 'sm' | 'md' | 'lg';
  variant?: 'brand' | 'outline' | 'ghost-dark';
  asChild?: boolean;
  loading?: boolean;
}

export function PrimaryButton({
  size = 'md',
  variant = 'brand',
  asChild = false,
  loading = false,
  className,
  disabled,
  type,
  ...props
}: PrimaryButtonProps) {
  return (
    <Button
      variant={variant === 'brand' ? 'primary' : 'ghost'}
      size={size}
      asChild={asChild}
      loading={loading}
      disabled={disabled}
      // 옛 래퍼는 type 을 강제하지 않아 form 안에서 submit 이었다. 그 동작을 유지한다.
      type={asChild ? type : (type ?? 'submit')}
      className={
        variant === 'ghost-dark'
          ? `border-white/25 bg-white/15 text-white hover:bg-white/25 active:bg-white/25 ${className ?? ''}`
          : className
      }
      {...props}
    />
  );
}
