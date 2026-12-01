import { z } from "zod";

export const SESSION_KEY = "register_state";
export const CODE_TTL = 180;
export const RESEND_COOLDOWN = 60;
export const STEP2_LOADING_MS = 750;
export const STEP2_SUCCESS_MS = 250;

export const emailSchema = z.object({
  email: z.string().email("올바른 이메일 형식을 입력해주세요."),
});

export const codeSchema = z.object({
  code: z
    .string()
    .length(6, "인증코드는 6자리입니다.")
    .regex(/^\d{6}$/, "숫자 6자리를 입력해주세요."),
});

export const nicknameSchema = z.object({
  nickname: z
    .string()
    .trim()
    .min(2, "닉네임은 2자 이상 입력해주세요.")
    .max(20, "닉네임은 20자 이하로 입력해주세요.")
    .regex(
      /^[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9]([가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9 _-]*[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9])?$/,
      "한글·영문·숫자·공백·밑줄·하이픈만 사용 가능하며, 첫/끝 글자는 한글·영문·숫자여야 합니다."
    )
    .regex(/[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z]/, "한글 또는 영문이 하나 이상 포함되어야 합니다."),
});

export const passwordSchema = z
  .object({
    password: z
      .string()
      .min(8, "비밀번호는 8자 이상이어야 합니다.")
      .max(32, "비밀번호는 32자 이하여야 합니다."),
    passwordConfirm: z.string(),
    agreedTerms: z
      .boolean()
      .refine((v) => v === true, { message: "이용약관에 동의해주세요." }),
    agreedPrivacy: z.boolean().refine((v) => v === true, {
      message: "개인정보 처리방침에 동의해주세요.",
    }),
  })
  .refine((v) => v.password === v.passwordConfirm, {
    message: "비밀번호가 일치하지 않습니다.",
    path: ["passwordConfirm"],
  });

export type EmailForm = z.infer<typeof emailSchema>;
export type CodeForm = z.infer<typeof codeSchema>;
export type NicknameForm = z.infer<typeof nicknameSchema>;
export type PasswordForm = z.infer<typeof passwordSchema>;
export type RegisterStep = 1 | 2 | 3 | 4 | 5;

export const formatTime = (s: number) => {
  const clamped = Math.max(0, s);
  return `${String(Math.floor(clamped / 60)).padStart(2, "0")}:${String(clamped % 60).padStart(2, "0")}`;
};
