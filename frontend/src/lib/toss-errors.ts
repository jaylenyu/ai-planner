const GENERIC_MESSAGE = "결제가 완료되지 않았습니다. 다른 결제 수단을 선택해 다시 시도해주세요.";

// Toss 가 failUrl 로 붙여 주는 `code` 중 사용자에게 안내할 만한 것만 문구로 매핑한다.
// 쿼리의 `message` 는 누구나 조작할 수 있는 값이라 화면에 그대로 출력하지 않는다.
const TOSS_ERROR_MESSAGES: Record<string, string> = {
  PAY_PROCESS_CANCELED: "결제를 취소하셨어요. 필요하시면 다시 시도해주세요.",
  PAY_PROCESS_ABORTED: "결제 진행 중 문제가 생겨 중단되었어요. 다시 시도해주세요.",
  REJECT_CARD_COMPANY: "카드사에서 결제를 거절했어요. 다른 카드로 시도하거나 카드사에 문의해주세요.",
  INVALID_CARD_NUMBER: "카드 정보가 올바르지 않아요. 다시 확인해주세요.",
  INVALID_CARD_EXPIRATION: "카드 유효기간이 올바르지 않아요. 다시 확인해주세요.",
  EXCEED_MAX_CARD_INSTALLMENT_PLAN: "선택한 할부 개월 수를 사용할 수 없어요.",
  NOT_SUPPORTED_CARD_TYPE: "지원하지 않는 카드예요. 다른 결제 수단을 선택해주세요.",
  EXCEED_MAX_AMOUNT: "결제 한도를 초과했어요. 다른 결제 수단을 선택해주세요.",
  INVALID_STOPPED_CARD: "정지된 카드예요. 다른 결제 수단을 선택해주세요.",
  NOT_AVAILABLE_PAYMENT: "지금은 이용할 수 없는 결제 수단이에요. 다른 수단을 선택해주세요.",
};

export function tossErrorMessage(code: string | null | undefined): string {
  if (!code) return GENERIC_MESSAGE;
  return Object.hasOwn(TOSS_ERROR_MESSAGES, code) ? TOSS_ERROR_MESSAGES[code] : GENERIC_MESSAGE;
}

// 화면에 보여 줄 코드는 형식이 맞을 때만(대문자/숫자/밑줄, 64자 이하) 노출한다.
export function displayableTossCode(code: string | null | undefined): string | null {
  return code && /^[A-Z0-9_]{1,64}$/.test(code) ? code : null;
}
