// 앱 화면 아래 결과 글 상자에 한 번에 보이는 글자 수에 맞춰 묘사를 줄이는 규칙(순수 함수).
// AI는 글자 수를 정확히 세지 못해서, 프롬프트로 목표를 주고 여기서 한 번 더 자른다.

/** 결과 글 상자(24sp, 화면 높이의 60%)에 스크롤 없이 들어가는 글자 수(공백 포함, 한 줄 약 14자 × 13~14줄). */
export const SCREEN_MAX_CHARS = 190;

/** 공백을 한 칸으로 정리하고, [max]자를 넘으면 그 안의 마지막 문장 끝(. ! ?)에서 자른다. */
export function clipToSentence(text: string, max: number): string {
  const t = text.trim().replace(/\s+/g, " ");
  if (t.length <= max) return t;
  const head = t.slice(0, max);
  const end = Math.max(head.lastIndexOf("."), head.lastIndexOf("!"), head.lastIndexOf("?"));
  if (end > 0) return head.slice(0, end + 1).trim();
  // 문장 끝이 없으면(한 문장이 너무 김) 마지막 띄어쓰기에서 자른다.
  const space = head.lastIndexOf(" ");
  return (space > 0 ? head.slice(0, space) : head).trim();
}
