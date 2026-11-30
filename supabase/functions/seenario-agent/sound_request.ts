// sound: 소리 모드를 켤 때 앱이 보내는 조용한 요청. 묘사 문장 없이 곡만 고른다.
// 사진 → 모델 1번(tags, existing_sounds) → tools/sound.ts로 곡 고르기 → play_sound(없으면 빈 actions).
// 사용자가 다른 모델(젬마·네모트론)을 골랐으면 그 모델로 먼저 부르고, 실패하면 안내 없이 기본 Gemini로 다시 처리한다(router.ts).
// history는 쓰지 않는다.

import { callGemini, extractText, parseJsonText } from "../_shared/gemini.ts";
import {
  callOpenRouter,
  imagePart,
  jsonOnlyInstruction,
  messageText,
  unwrapSchemaEcho,
  type OpenRouterChoice,
} from "../_shared/openrouter.ts";
import type { SoundMode } from "../_shared/sound_pick.ts";
import { SOUND_TAG_KEYS } from "../_shared/sound_tags.ts";
import { soundInstruction } from "./prompts.ts";
import { withModelFallback } from "./router.ts";
import { logPick, playAction } from "./sound_tools.ts";
import { type AgentAction, type AgentContext, AgentError, type AgentResponse, EXISTING_SOUNDS, remainingMs } from "./types.ts";

const SOUND_ONLY_SCHEMA = {
  type: "OBJECT",
  properties: {
    tags: { type: "ARRAY", items: { type: "STRING", enum: SOUND_TAG_KEYS } },
    existing_sounds: { type: "ARRAY", items: { type: "STRING", enum: [...EXISTING_SOUNDS] } },
  },
  required: ["tags", "existing_sounds"],
};

export async function soundOnly(ctx: AgentContext): Promise<AgentResponse> {
  // sound_mode가 off인 요청은 index.ts에서 이미 막는다.
  if (!ctx.request.image) throw new AgentError(400, "image_required");
  return await withModelFallback(ctx, soundOpenRouter, soundGemini, { notice: false });
}

async function soundGemini(ctx: AgentContext, models?: readonly string[]): Promise<AgentResponse> {
  const body = {
    contents: [{
      role: "user",
      parts: [
        { text: soundInstruction() },
        { inline_data: { mime_type: "image/jpeg", data: ctx.request.image } },
      ],
    }],
    generationConfig: {
      thinkingConfig: { thinkingLevel: "minimal" },
      responseMimeType: "application/json",
      responseSchema: SOUND_ONLY_SCHEMA,
    },
  };

  const result = await callGemini(body, { deadlineMs: remainingMs(ctx), models });
  if (!result.data) throw new AgentError(502, "gemini_failed");
  return await finish(ctx, extractText(result.data), result.model);
}

async function soundOpenRouter(choice: OpenRouterChoice, ctx: AgentContext): Promise<AgentResponse> {
  const result = await callOpenRouter(choice, {
    messages: [{
      role: "user",
      content: [
        { type: "text", text: `${soundInstruction()}\n\n${jsonOnlyInstruction(SOUND_ONLY_SCHEMA)}` },
        imagePart(ctx.request.image!),
      ],
    }],
    jsonMode: true,
  }, remainingMs(ctx));
  if (!result.message) throw new AgentError(502, "openrouter_failed");
  return await finish(ctx, messageText(result.message), result.model);
}

/** 모델 응답 글자에서 태그를 꺼내 곡을 고른다. */
async function finish(ctx: AgentContext, text: string, model: string): Promise<AgentResponse> {
  // OpenRouter 모델이 스키마 모양을 흉내 낸 답도 읽는다(Gemini 답에는 영향 없음).
  const parsed = unwrapSchemaEcho(parseJsonText(text));
  if (!parsed) {
    console.error("sound empty response", model);
    throw new AgentError(502, "empty_response");
  }
  console.log(`sound ok model=${model}`);

  const actions: AgentAction[] = [];
  const pick = await logPick(ctx, ctx.request.sound_mode as SoundMode, parsed.tags, parsed.existing_sounds, "sound");
  if (pick.sound) actions.push(playAction(pick.sound));
  return { speech: "", display: "", actions };
}
