// watch(지켜보기): 앱이 휴대폰 안에서 장면이 바뀐 것 같을 때 보내는 요청.
// - 사진 1장(첫 요청, 기준 장면): 지금 모습을 한 문장으로 알린다.
// - 사진 2장(previous_image = 아까, image = 지금): Gemini 1번으로 의미 있는 변화인지 보고, 맞으면 한 문장.
//   아니면 speech는 빈 문자열이고 앱은 읽지 않는다.
// 늦은 알림은 의미가 없어서 시간 제한을 짧게 둔다. 기억 저장·곡 고르기·사진 검사는 하지 않는다.
// 사진과 말 전문은 로그에 남기지 않는다.

import { callGemini, extractText, parseJsonText } from "../_shared/gemini.ts";
import { systemPrompt, watchInstruction } from "./prompts.ts";
import { type AgentContext, AgentError, type AgentResponse, remainingMs } from "./types.ts";

/** watch 응답 시간. 몇 초 늦은 변화 알림은 이미 지난 일이라 짧게 둔다. */
export const WATCH_DEADLINE_MS = 8_000;
/** speech 최대 길이. 넘으면 문장 끝에서 자른다. */
export const MAX_WATCH_SPEECH = 120;
/** 같은 말을 되풀이하지 않도록 비교 요청에 같이 보여 주는 최근 에이전트 말 수. */
export const RECENT_WATCH_LINES = 3;

const WATCH_SCHEMA = {
  type: "OBJECT",
  properties: { changed: { type: "BOOLEAN" }, speech: { type: "STRING" } },
  required: ["changed", "speech"],
};

export async function watch(ctx: AgentContext): Promise<AgentResponse> {
  const { request } = ctx;
  if (!request.image) throw new AgentError(400, "image_required");
  const hasPrevious = !!request.previous_image;

  const parts: unknown[] = [{ text: watchInstruction(hasPrevious) }];
  const recent = hasPrevious ? recentAgentLines(request.history) : [];
  if (recent.length > 0) {
    parts.push({ text: "최근에 이미 알려 준 말(같은 내용은 되풀이하지 마):\n" + recent.map((t) => "- " + t).join("\n") });
  }
  if (hasPrevious) {
    parts.push({ text: "첫째 사진(아까):" }, { inline_data: { mime_type: "image/jpeg", data: request.previous_image } });
    parts.push({ text: "둘째 사진(지금):" });
  }
  parts.push({ inline_data: { mime_type: "image/jpeg", data: request.image } });

  const body = {
    systemInstruction: { parts: [{ text: systemPrompt(request.sound_mode, true, true) }] },
    contents: [{ role: "user", parts }],
    // 변화 판단은 깊은 추론이 필요 없으므로 생각 단계를 최소로 줄여 빨리 답하게 한다.
    generationConfig: {
      thinkingConfig: { thinkingLevel: "minimal" },
      responseMimeType: "application/json",
      responseSchema: WATCH_SCHEMA,
    },
  };

  const result = await callGemini(body, { deadlineMs: Math.min(WATCH_DEADLINE_MS, remainingMs(ctx)) });
  if (!result.data) throw new AgentError(502, "gemini_failed");

  const text = extractText(result.data);
  const speech = watchSpeech(parseJsonText(text), text, hasPrevious);
  console.log(`watch model=${result.model} images=${hasPrevious ? 2 : 1} changed=${speech ? "yes" : "no"}`);
  return { speech, display: speech, actions: [], expects_reply: false };
}

/** 대화 기록에서 최근 에이전트 말 [RECENT_WATCH_LINES]개(오래된 것부터). 빈 말은 뺀다(순수 함수). */
export function recentAgentLines(history: { role: string; text: string }[] | undefined): string[] {
  return (history ?? [])
    .filter((h) => h?.role === "agent" && typeof h.text === "string" && h.text.trim() !== "")
    .map((h) => h.text.trim().replace(/\s+/g, " "))
    .slice(-RECENT_WATCH_LINES);
}

/**
 * Gemini 응답을 앱에 보낼 한 문장으로 정리한다(순수 함수).
 * - 비교(사진 2장)에서는 changed가 true이고 말이 있을 때만. JSON이 아니면 조용히(빈 문자열).
 * - 첫 요청(사진 1장)은 늘 지금 모습을 말한다. JSON이 아니면 글자 그대로.
 * - 너무 길면 [MAX_WATCH_SPEECH] 안의 마지막 문장 끝에서 자른다.
 */
export function watchSpeech(parsed: any, rawText: string, hasPrevious: boolean): string {
  let speech: string;
  if (hasPrevious) {
    speech = parsed?.changed === true && typeof parsed?.speech === "string" ? parsed.speech : "";
  } else {
    speech = typeof parsed?.speech === "string" ? parsed.speech : parsed ? "" : rawText;
  }
  return clip(speech.trim().replace(/\s+/g, " "));
}

function clip(text: string): string {
  if (text.length <= MAX_WATCH_SPEECH) return text;
  const head = text.slice(0, MAX_WATCH_SPEECH);
  const end = Math.max(head.lastIndexOf("."), head.lastIndexOf("!"), head.lastIndexOf("?"));
  return end > 0 ? head.slice(0, end + 1).trim() : head.trim();
}
