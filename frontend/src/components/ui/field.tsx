'use client';

import * as React from 'react';
import { ChevronDown, CircleAlert } from 'lucide-react';

import { cn } from '@/lib/utils';

/* ---------- Field: 라벨 + 도움말 + 에러를 컨트롤에 aria 로 연결 ---------- */

interface FieldContextValue {
  id: string;
  helpId?: string;
  errorId?: string;
  invalid: boolean;
  required: boolean;
}
const FieldContext = React.createContext<FieldContextValue | null>(null);

export interface FieldProps {
  label: React.ReactNode;
  help?: React.ReactNode;
  /** 문자열/노드가 있으면 invalid 상태. role="alert" 로 읽힌다. */
  error?: React.ReactNode;
  required?: boolean;
  className?: string;
  children: React.ReactNode;
}

export function FieldError({ id, children }: { id?: string; children: React.ReactNode }) {
  return (
    <p id={id} role="alert" className="flex items-start gap-1.5 text-[0.875rem] font-semibold text-danger">
      <CircleAlert aria-hidden="true" className="mt-0.5 size-4.5 shrink-0" />
      <span>{children}</span>
    </p>
  );
}

export function Field({ label, help, error, required = false, className, children }: FieldProps) {
  const id = React.useId();
  const invalid = Boolean(error);
  const ctx: FieldContextValue = {
    id,
    helpId: help ? `${id}-help` : undefined,
    errorId: invalid ? `${id}-error` : undefined,
    invalid,
    required,
  };
  return (
    <FieldContext.Provider value={ctx}>
      <div className={cn('grid min-w-0 content-start gap-1.5', className)}>
        <label htmlFor={id} className="text-[0.9375rem] font-bold">
          {label}
          {required ? (
            <span aria-hidden="true" className="ml-0.5 text-danger">
              *
            </span>
          ) : null}
        </label>
        {children}
        {help ? (
          <p id={ctx.helpId} className="text-caption text-fg-muted">
            {help}
          </p>
        ) : null}
        {invalid ? <FieldError id={ctx.errorId}>{error}</FieldError> : null}
      </div>
    </FieldContext.Provider>
  );
}

function useControlProps(props: {
  id?: string;
  'aria-describedby'?: string;
  'aria-invalid'?: React.AriaAttributes['aria-invalid'];
  required?: boolean;
}) {
  const ctx = React.useContext(FieldContext);
  const describedBy = [props['aria-describedby'], ctx?.helpId, ctx?.errorId].filter(Boolean).join(' ') || undefined;
  return {
    id: props.id ?? ctx?.id,
    'aria-describedby': describedBy,
    'aria-invalid': props['aria-invalid'] ?? (ctx?.invalid ? true : undefined),
    required: props.required ?? (ctx?.required || undefined),
  };
}

/* ---------- 텍스트 컨트롤 ---------- */

const controlBase = cn(
  'w-full min-w-0 rounded-sm border-(length:--bw) border-border-strong bg-surface px-3.5 text-body text-fg',
  'transition-[border-color,box-shadow] duration-(--dur-fast)',
  'placeholder:text-fg-muted placeholder:opacity-100',
  'hover:border-fg-muted',
  'focus:border-focus focus:outline-2 focus:outline-offset-2 focus:outline-focus',
  'aria-invalid:border-danger',
  'disabled:cursor-not-allowed disabled:border-border disabled:bg-surface-2 disabled:text-fg-muted',
  'read-only:bg-surface-2',
);

export const Input = React.forwardRef<HTMLInputElement, React.InputHTMLAttributes<HTMLInputElement>>(
  ({ className, ...props }, ref) => {
    const a11y = useControlProps(props);
    return <input ref={ref} className={cn(controlBase, 'min-h-(--ctl-md)', className)} {...props} {...a11y} />;
  },
);
Input.displayName = 'Input';

export const Textarea = React.forwardRef<HTMLTextAreaElement, React.TextareaHTMLAttributes<HTMLTextAreaElement>>(
  ({ className, ...props }, ref) => {
    const a11y = useControlProps(props);
    return (
      <textarea
        ref={ref}
        className={cn(controlBase, 'min-h-24 resize-y py-2.5 leading-[1.55]', className)}
        {...props}
        {...a11y}
      />
    );
  },
);
Textarea.displayName = 'Textarea';

export const Select = React.forwardRef<HTMLSelectElement, React.SelectHTMLAttributes<HTMLSelectElement>>(
  ({ className, children, ...props }, ref) => {
    const a11y = useControlProps(props);
    return (
      <div className="relative">
        <select
          ref={ref}
          className={cn(controlBase, 'min-h-(--ctl-md) appearance-none truncate pr-10', className)}
          {...props}
          {...a11y}
        >
          {children}
        </select>
        <ChevronDown
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 right-3 size-5 -translate-y-1/2 text-fg-muted"
        />
      </div>
    );
  },
);
Select.displayName = 'Select';

/* ---------- 체크박스 / 라디오 ---------- */

interface ChoiceProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'type'> {
  ref?: React.Ref<HTMLInputElement>;
  label: React.ReactNode;
  description?: React.ReactNode;
}

function Choice({ type, ref, label, description, className, id, ...props }: ChoiceProps & { type: 'checkbox' | 'radio' }) {
  const autoId = React.useId();
  const inputId = id ?? autoId;
  const descId = description ? `${inputId}-desc` : undefined;
  return (
    <label
      htmlFor={inputId}
      className={cn(
        'flex min-h-9 cursor-pointer items-start gap-2.5 py-1.5 text-body has-disabled:cursor-not-allowed has-disabled:text-fg-muted pointer-coarse:min-h-11 pointer-coarse:gap-3 pointer-coarse:py-2.5',
        className,
      )}
    >
      <input
        ref={ref}
        id={inputId}
        type={type}
        aria-describedby={descId}
        className="mt-px size-5 shrink-0 cursor-pointer accent-brand-600 disabled:cursor-not-allowed"
        {...props}
      />
      <span>
        {label}
        {description ? (
          <small id={descId} className="block text-caption text-fg-muted">
            {description}
          </small>
        ) : null}
      </span>
    </label>
  );
}

export function Checkbox(props: ChoiceProps) {
  return <Choice type="checkbox" {...props} />;
}

export function Radio(props: ChoiceProps) {
  return <Choice type="radio" {...props} />;
}

/** 라디오/체크 묶음: fieldset + legend + 에러 연결. */
export function FieldGroup({
  legend,
  help,
  error,
  className,
  children,
}: {
  legend: React.ReactNode;
  help?: React.ReactNode;
  error?: React.ReactNode;
  className?: string;
  children: React.ReactNode;
}) {
  const id = React.useId();
  const helpId = help ? `${id}-help` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  return (
    <fieldset
      aria-describedby={[helpId, errorId].filter(Boolean).join(' ') || undefined}
      aria-invalid={error ? true : undefined}
      className={cn('grid min-w-0 gap-1', className)}
    >
      <legend className="mb-1 text-[0.9375rem] font-bold">{legend}</legend>
      {children}
      {help ? (
        <p id={helpId} className="text-caption text-fg-muted">
          {help}
        </p>
      ) : null}
      {error ? <FieldError id={errorId}>{error}</FieldError> : null}
    </fieldset>
  );
}

/* ---------- 스위치 ---------- */

export interface SwitchProps extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'onChange'> {
  checked: boolean;
  onCheckedChange: (checked: boolean) => void;
  /** 있으면 라벨과 함께 한 줄(switch-row)로 그린다. 없으면 aria-label 이 필요하다. */
  label?: React.ReactNode;
  description?: React.ReactNode;
}

export const Switch = React.forwardRef<HTMLButtonElement, SwitchProps>(
  ({ checked, onCheckedChange, label, description, className, id, ...props }, ref) => {
    const autoId = React.useId();
    const switchId = id ?? autoId;
    const labelId = label ? `${switchId}-label` : undefined;
    const descId = description ? `${switchId}-desc` : undefined;
    const control = (
      <button
        ref={ref}
        id={switchId}
        type="button"
        role="switch"
        aria-checked={checked}
        aria-labelledby={labelId}
        aria-describedby={descId}
        onClick={() => onCheckedChange(!checked)}
        className={cn(
          'relative h-8 w-13 shrink-0 cursor-pointer rounded-pill border-(length:--bw) border-border-strong bg-surface-2 p-0',
          'transition-colors duration-(--dur-base)',
          // 보이는 높이는 32px 이지만 누르는 영역은 44px 이 되도록 위아래로 넓힌다
          "before:absolute before:inset-x-0 before:-inset-y-1.5 before:content-['']",
          'after:absolute after:top-1/2 after:left-0.75 after:size-5.5 after:-translate-y-1/2 after:rounded-full after:bg-fg-muted',
          'after:transition-[translate,background-color] after:duration-(--dur-base) after:ease-out-soft',
          'aria-checked:border-brand-600 aria-checked:bg-brand-600 aria-checked:after:translate-x-5.5 aria-checked:after:bg-on-brand',
          'disabled:cursor-not-allowed disabled:border-border disabled:bg-surface-2 disabled:after:bg-border-strong',
          !label && className,
        )}
        {...props}
      />
    );
    if (!label) return control;
    return (
      <div className={cn('flex min-h-10 items-center justify-between gap-4 pointer-coarse:min-h-11', className)}>
        <div>
          <span id={labelId} className="text-body">
            {label}
          </span>
          {description ? (
            <p id={descId} className="text-caption text-fg-muted">
              {description}
            </p>
          ) : null}
        </div>
        {control}
      </div>
    );
  },
);
Switch.displayName = 'Switch';
