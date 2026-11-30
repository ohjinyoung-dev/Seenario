// 사용자가 고른 모델로 처리하고, 실패하면 같은 요청 안에서 기본 Gemini로 다시 처리한다.
// - gemini: 기본 Gemini 모델(GEMINI_MODELS)만.
// - gemma: 같은 Gemini 키로 젬마 모델(GEMMA_MODELS)을 부른다. 실패하면 기본 Gemini.
// - nemotron: OpenRouter. 실패하면 기본 Gemini.
// - 고른 모델에는 남은 시간에서 기본 Gemini 몫(GEMINI_RESERVE_MS)을 뺀 만큼만 준다.
// - 400대 AgentError(예: image_required)는 요청 자체 문제라 Gemini로 넘기지 않고 그대로 던진다.

import { GEMMA_MODELS } from "../_shared/gemini.ts";
import { type AltChoice, HAS_OPENROUTER_KEY, MODEL_LABELS, type OpenRouterChoice } from "../_shared/openrouter.ts";
import { type AgentContext, AgentError, type AgentResponse, remainingMs } from "./types.ts";

/** 고른 모델이 실패해도 기본 Gemini가 답할 수 있도록 남겨 두는 시간. */
export const GEMINI_RESERVE_MS = 5_000;
/** 고른 모델에 줄 시간이 이보다 적으면 부르지 않고 바로 기본 Gemini로. */
const MIN_ALT_MS = 3_000;
/**
 * 고른 모델에 주는 최대 시간. 붐빌 때 고른 모델이 오래 끌면 기본 Gemini도 시간이 모자라 전체가 실패해서,
 * 기본 Gemini가 8초 이상 쓸 수 있게 한다(서버 전체 15초).
 */
export const ALT_MAX_MS = 7_000;

/** 받침이 있으면 "이", 없으면 "가". 한글이 아니면 "가". */
export function subjectParticle(word: string): string {
  const code = word.charCodeAt(word.length - 1) - 0xac00;
  if (code < 0 || code > 11171) return "가";
  return code % 28 === 0 ? "가" : "이";
}

/** 기본 Gemini로 대신 답했을 때 앞에 붙이는 안내. */
export function fallbackNotice(choice: AltChoice): string {
  const label = MODEL_LABELS[choice];
  return `${label}${subjectParticle(label)} 응답하지 않아 ${MODEL_LABELS.gemini}로 답했어요.`;
}

/** Gemini API로 처리하는 함수. models가 있으면 그 모델들만 부른다(젬마). */
export type GeminiHandler = (ctx: AgentContext, models?: readonly string[]) => Promise<AgentResponse>;
/** OpenRouter로 처리하는 함수. */
export type OpenRouterHandler = (choice: OpenRouterChoice, ctx: AgentContext) => Promise<AgentResponse>;

export type FallbackOptions = {
  /** true면 기본 Gemini로 대신 답했을 때 speech/display 앞에 안내를 붙인다(sound는 조용한 요청이라 false). */
  notice: boolean;
};

export async function withModelFallback(
  ctx: AgentContext,
  openRouter: OpenRouterHandler,
  gemini: GeminiHandler,
  options: FallbackOptions,
): Promise<AgentResponse> {
  const choice = ctx.request.model;
  if (choice === "gemini") return await gemini(ctx);

  const budget = Math.min(remainingMs(ctx) - GEMINI_RESERVE_MS, ALT_MAX_MS);
  const unavailable = choice === "nemotron" && !HAS_OPENROUTER_KEY ? "no OPENROUTER_API_KEY" : null;
  if (unavailable || budget < MIN_ALT_MS) {
    console.log(`model=${choice} skipped: ${unavailable ?? `budget ${budget}ms`}`);
  } else {
    const altCtx = { ...ctx, deadlineAt: Date.now() + budget };
    try {
      return choice === "gemma" ? await gemini(altCtx, GEMMA_MODELS) : await openRouter(choice, altCtx);
    } catch (e) {
      if (e instanceof AgentError && e.status >= 400 && e.status < 500) throw e;
      console.error(`model=${choice} failed → gemini`, e instanceof AgentError ? e.code : String(e));
    }
  }

  const response = await gemini(ctx);
  if (!options.notice || !response.speech) return response;
  const notice = fallbackNotice(choice);
  return {
    ...response,
    speech: `${notice} ${response.speech}`,
    display: response.display ? `${notice} ${response.display}` : response.display,
  };
}
