'use client';

import { Dialog } from '@/components/ui/dialog';
import { PrivacyContent } from './PrivacyContent';
import { TermsContent } from './TermsContent';

interface LegalPolicyDialogProps {
  open: boolean;
  type: 'terms' | 'privacy' | null;
  onOpenChange: (open: boolean) => void;
}

export function LegalPolicyDialog({
  open,
  type,
  onOpenChange,
}: LegalPolicyDialogProps) {
  const title =
    type === 'terms' ? '이용약관' : type === 'privacy' ? '개인정보 처리방침' : '';

  return (
    <Dialog open={open} onOpenChange={onOpenChange} title={title} presentation="document">
      {type === 'terms' ? (
        <TermsContent embedded />
      ) : type === 'privacy' ? (
        <PrivacyContent embedded />
      ) : null}
    </Dialog>
  );
}
