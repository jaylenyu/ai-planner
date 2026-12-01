import { Stepper } from "@/components/ui/stepper";

const STEPS = ["이메일", "코드 입력", "닉네임", "비밀번호"];

/** "회원가입 n / 4" + 4분할 막대. step 은 1~4. */
export function RegisterProgress({ step }: { step: 1 | 2 | 3 | 4 }) {
  return <Stepper variant="bar" steps={STEPS} current={step - 1} prefix="회원가입" className="mb-6" />;
}
