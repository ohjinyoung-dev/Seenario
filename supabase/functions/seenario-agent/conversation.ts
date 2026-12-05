// speech에서 대화 기록을 Gemini contents로 바꾼다.
// - 앱은 생각하는 중에 새 말이 오면 앞 요청을 취소하고, 답하지 못한 앞 말을 사용자 말로만 대화 기록에 넣은 뒤 새 말을 보낸다.
//   그래서 대화 기록에 사용자 말이 연달아 올 수 있다(끝에 오면 지금 말과 이어진다).
// - 연달아 온 사용자 말은 한 차례로 묶고 "먼저 한 말:", "이어서 한 말:"을 붙인다. 모델이 앞 말을 지나치지 않게 하기 위해서다.

import type { HistoryItem } from "./types.ts";

export type Content = { role: "user" | "model"; parts: unknown[] };

export const FIRST_LABEL = "먼저 한 말:";
export const NEXT_LABEL = "이어서 한 말:";

/** 연달아 온 사용자 말 묶음을 한 글로. 하나면 그대로 둔다. */
export function joinUserTexts(texts: string[]): string {
  if (texts.length <= 1) return texts[0] ?? "";
  return texts.map((t, i) => `${i === 0 ? FIRST_LABEL : NEXT_LABEL} ${t}`).join("\n");
}

/** 대화 기록 끝에 있는, 아직 답하지 않은 사용자 말들(오래된 것부터). */
export function trailingUserTexts(history: HistoryItem[]): string[] {
  const texts: string[] = [];
  for (let i = history.length - 1; i >= 0 && history[i].role === "user"; i--) texts.unshift(history[i].text);
  return texts;
}

/**
 * 대화 기록과 지금 말로 contents를 만든다. 연달아 온 사용자 말은 한 차례로 묶는다.
 * 지금 차례(답하지 않은 앞 말 + 지금 말)에는 [extraParts](사진)를 붙인다.
 */
export function buildContents(history: HistoryItem[], input: string, extraParts: unknown[] = []): Content[] {
  const contents: Content[] = [];
  let userTexts: string[] = [];
  for (const h of history) {
    if (h.role === "user") {
      userTexts.push(h.text);
      continue;
    }
    if (userTexts.length > 0) {
      contents.push({ role: "user", parts: [{ text: joinUserTexts(userTexts) }] });
      userTexts = [];
    }
    contents.push({ role: "model", parts: [{ text: h.text }] });
  }
  userTexts.push(input);
  contents.push({ role: "user", parts: [{ text: joinUserTexts(userTexts) }, ...extraParts] });
  return contents;
}

/** 기억을 찾을 글: 답하지 않은 앞 말까지 함께. */
export function recallQuery(history: HistoryItem[], input: string): string {
  return [...trailingUserTexts(history), input].join(" ");
}
