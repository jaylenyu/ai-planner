import * as React from 'react';
import { cn } from '@/lib/utils';

interface SectionLayoutProps {
  id?: string;
  eyebrow?: string;
  heading?: React.ReactNode;
  subheading?: string;
  align?: 'left' | 'center';
  background?: 'white' | 'alt';
  className?: string;
  headingClassName?: string;
  children?: React.ReactNode;
}

const bgMap: Record<NonNullable<SectionLayoutProps['background']>, string> = {
  white: 'bg-surface',
  alt: 'bg-surface-2',
};

export function SectionLayout({
  id,
  eyebrow,
  heading,
  subheading,
  align = 'center',
  background = 'white',
  className,
  headingClassName,
  children,
}: SectionLayoutProps) {
  const isCenter = align === 'center';

  return (
    <section
      id={id}
      className={cn('py-[clamp(3.5rem,6vw,6rem)]', bgMap[background], className)}
    >
      <div className="mx-auto max-w-6xl px-4 sm:px-6">
        {(eyebrow || heading || subheading) && (
          <div
            className={cn(
              'mb-[clamp(2rem,4vw,3.5rem)]',
              isCenter ? 'text-center' : 'text-left',
            )}
          >
            {eyebrow && <p className="mb-3 text-label font-bold uppercase tracking-[0.14em] text-brand-700">{eyebrow}</p>}
            {heading && (
              <h2
                className={cn(
                  'text-balance text-h2 font-extrabold',
                  isCenter && 'mx-auto max-w-3xl',
                  headingClassName,
                )}
              >
                {heading}
              </h2>
            )}
            {subheading && (
              <p
                className={cn(
                  'mt-3 leading-relaxed text-balance text-fg-muted',
                  isCenter ? 'mx-auto max-w-2xl' : 'max-w-2xl',
                )}
              >
                {subheading}
              </p>
            )}
          </div>
        )}
        {children}
      </div>
    </section>
  );
}
