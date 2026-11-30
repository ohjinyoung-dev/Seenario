// describe: 반복 없이 고정 순서로 처리한다. 사진 → 모델 1번 → 묘사(+소리 모드면 태그로 곡 고르기 → play_sound).
// detail이 brief(기본 모드)면 묘사를 1~2문장으로 짧게 한다.
// 사용자가 다른 모델(젬마·네모트론)을 골랐으면 그 모델로 먼저 부르고, 실패하면 기본 Gemini로 다시 처리한다(router.ts).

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
import { briefDescribeInstruction, describeInstruction, POLITE_REMINDER, systemPrompt } from "./prompts.ts";
import { withModelFallback } from "./router.ts";
import { logPick, playAction } from "./sound_tools.ts";
import { type AgentAction, type AgentContext, AgentError, type AgentResponse, EXISTING_SOUNDS, remainingMs } from "./types.ts";

const SPEECH_ONLY_SCHEMA = {
  type: "OBJECT",
  properties: { speech: { type: "STRING" } },
  required: ["speech"],
};

const WITH_SOUND_SCHEMA = {
  type: "OBJECT",
  properties: {
    speech: { type: "STRING" },
    tags: { type: "ARRAY", items: { type: "STRING", enum: SOUND_TAG_KEYS } },
    existing_sounds: { type: "ARRAY", items: { type: "STRING", enum: [...EXISTING_SOUNDS] } },
  },
  required: ["speech", "tags", "existing_sounds"],
};

export async function describe(ctx: AgentContext): Promise<AgentResponse> {
  // 사진이 없으면 앱이 기존 describe-scene으로 대신 묘사한다.
  if (!ctx.request.image) throw new AgentError(400, "image_required");
  return await withModelFallback(ctx, describeOpenRouter, describeGemini, { notice: true });
}

function instruction(ctx: AgentContext): string {
  const soundOn = ctx.request.sound_mode !== "off";
  return ctx.request.detail === "brief" ? briefDescribeInstruction(soundOn) : describeInstruction(soundOn);
}

function schema(ctx: AgentContext) {
  return ctx.request.sound_mode !== "off" ? WITH_SOUND_SCHEMA : SPEECH_ONLY_SCHEMA;
}

async function describeGemini(ctx: AgentContext, models?: readonly string[]): Promise<AgentResponse> {
  const { request } = ctx;
  const body = {
    systemInstruction: { parts: [{ text: systemPrompt(request.sound_mode, true) }] },
    contents: [{
      role: "user",
      parts: [
        { text: instruction(ctx) },
        { inline_data: { mime_type: "image/jpeg", data: request.image } },
      ],
    }],
    // 풍경 묘사는 깊은 추론이 필요 없으므로 생각 단계를 최소로 줄여 응답 속도를 높인다.
    generationConfig: {
      thinkingConfig: { thinkingLevel: "minimal" },
      responseMimeType: "application/json",
      responseSchema: schema(ctx),
    },
  };

  const result = await callGemini(body, { deadlineMs: remainingMs(ctx), models });
  if (!result.data) throw new AgentError(502, "gemini_failed");
  return await finish(ctx, extractText(result.data), result.model);
}

async function describeOpenRouter(choice: OpenRouterChoice, ctx: AgentContext): Promise<AgentResponse> {
  const { request } = ctx;
  const result = await callOpenRouter(choice, {
    messages: [
      { role: "system", content: systemPrompt(request.sound_mode, true) },
      {
        role: "user",
        content: [
          { type: "text", text: `${instruction(ctx)}\n\n${jsonOnlyInstruction(schema(ctx))}\n\n${POLITE_REMINDER}` },
          imagePart(request.image!),
        ],
      },
    ],
    jsonMode: true,
  }, remainingMs(ctx));
  if (!result.message) throw new AgentError(502, "openrouter_failed");
  return await finish(ctx, messageText(result.message), result.model);
}

/** 모델 응답 글자에서 묘사를 꺼내고, 소리 모드면 곡을 고른다. */
async function finish(ctx: AgentContext, text: string, model: string): Promise<AgentResponse> {
  const { request } = ctx;
  // OpenRouter 모델이 스키마 모양을 흉내 낸 답도 읽는다(Gemini 답에는 영향 없음).
  const parsed = unwrapSchemaEcho(parseJsonText(text));
  // JSON이 아니면 글자 그대로를 묘사로 쓴다.
  const speech = (typeof parsed?.speech === "string" ? parsed.speech : parsed ? "" : text).trim();
  if (!speech) {
    console.error("describe empty response", model, text.slice(0, 200));
    throw new AgentError(502, "empty_response");
  }
  console.log(`describe ok model=${model} detail=${request.detail}`);

  const actions: AgentAction[] = [];
  if (request.sound_mode !== "off") {
    const pick = await logPick(ctx, request.sound_mode as SoundMode, parsed?.tags, parsed?.existing_sounds, "describe");
    if (pick.sound) actions.push(playAction(pick.sound));
  }
  return { speech, display: speech, actions };
}
