// speech: 생각 → 도구 사용 → 판단을 최대 MAX_ROUNDS번 반복한 뒤 문장으로 답한다(Gemini 함수 호출).
// - 기억 도구(remember, update_profile)는 항상, 소리 도구(pick_sound, stop_sound)는 소리 모드가 켜져 있을 때만 준다.
// - 첫 라운드 전에 프로필과 사용자 말과 비슷한 기억을 찾아 system 프롬프트에 넣는다(실패하면 기억 없이 진행).

import { callGemini, extractText, responseParts } from "../_shared/gemini.ts";
import { buildContents, type Content, recallQuery } from "./conversation.ts";
import type { SoundMode } from "../_shared/sound_pick.ts";
import { endsWithQuestion, findMemories, formatMemoriesForPrompt, loadProfile, withTimeout } from "./memory.ts";
import { MEMORY_TOOL_DECLARATIONS, MEMORY_TOOL_NAMES, runMemoryTool } from "./memory_tools.ts";
import { memoryInstruction, speechInstruction, systemPrompt } from "./prompts.ts";
import { runSoundTool, SOUND_TOOL_DECLARATIONS } from "./sound_tools.ts";
import { type AgentAction, type AgentContext, AgentError, type AgentResponse, remainingMs } from "./types.ts";

/** Gemini 호출 최대 횟수. 마지막 호출은 도구 없이 반드시 문장으로 끝낸다. */
const MAX_ROUNDS = 3;
/** 남은 시간이 이보다 적으면 다음 라운드를 시작하지 않는다. */
const MIN_ROUND_MS = 1_500;
/** 프로필 읽기와 비슷한 기억 찾기에 쓰는 최대 시간. */
const MEMORY_LOOKUP_MS = 1_500;

type FunctionCall = { id?: string; name: string; args?: Record<string, unknown> };

export async function converse(ctx: AgentContext): Promise<AgentResponse> {
  const { request } = ctx;
  const hasImage = !!request.image;
  const soundOn = request.sound_mode !== "off";

  // 답하지 못한 앞 말(생각하는 중에 새 말로 취소된 요청)은 지금 말과 한 차례로 묶는다(conversation.ts).
  const imageParts = hasImage ? [{ inline_data: { mime_type: "image/jpeg", data: request.image } }] : [];
  const contents: Content[] = buildContents(request.history, request.input, imageParts);

  const memoryBlock = await recallForSpeech(ctx);
  const system = systemPrompt(request.sound_mode, hasImage) + "\n\n" + speechInstruction(soundOn) + "\n\n" +
    memoryInstruction(memoryBlock);
  const declarations = [...MEMORY_TOOL_DECLARATIONS, ...(soundOn ? SOUND_TOOL_DECLARATIONS : [])];
  const actions: AgentAction[] = [];
  let preferModel: string | undefined;

  for (let round = 1; round <= MAX_ROUNDS; round++) {
    const left = remainingMs(ctx);
    if (left < MIN_ROUND_MS) throw new AgentError(504, "timeout");
    const last = round === MAX_ROUNDS;

    const body = {
      systemInstruction: { parts: [{ text: system }] },
      contents,
      tools: [{ functionDeclarations: declarations }],
      // 마지막 라운드는 도구를 못 쓰게 해서 반드시 문장으로 답하게 한다.
      toolConfig: { functionCallingConfig: { mode: last ? "NONE" : "AUTO" } },
      generationConfig: { thinkingConfig: { thinkingLevel: "minimal" } },
    };

    const started = Date.now();
    const result = await callGemini(body, { deadlineMs: left, preferModel });
    if (!result.data) throw new AgentError(502, "gemini_failed");
    preferModel = result.model;

    const parts = responseParts(result.data);
    const calls = parts
      .map((p) => p.functionCall as FunctionCall | undefined)
      .filter((c): c is FunctionCall => !!c?.name);
    console.log(
      `round ${round} model=${result.model} ms=${Date.now() - started} calls=${JSON.stringify(calls.map((c) => c.name))}`,
    );

    // 마지막 라운드에서 모델이 규칙을 어기고 도구를 불러도 더 돌지 않고 글자만 쓴다.
    if (calls.length === 0 || last) {
      const speech = extractText(result.data);
      if (!speech) throw new AgentError(502, "empty_response");
      return { speech, display: speech, actions, expects_reply: endsWithQuestion(speech) };
    }

    // 모델 응답은 생각 파트(thought signature)까지 그대로 다시 보내야 다음 라운드가 이어진다.
    contents.push({ role: "model", parts });
    const responses: unknown[] = [];
    for (const call of calls) {
      const args = call.args ?? {};
      const output = MEMORY_TOOL_NAMES.has(call.name)
        ? runMemoryTool(ctx, call.name, args)
        : soundOn
        ? await runSoundTool(ctx, request.sound_mode as SoundMode, call.name, args, actions)
        : { error: "unknown_tool" };
      responses.push({
        functionResponse: { ...(call.id ? { id: call.id } : {}), name: call.name, response: output },
      });
    }
    contents.push({ role: "user", parts: responses });
  }
  // 마지막 라운드에서 항상 return하므로 여기까지 오지 않는다.
  throw new AgentError(502, "too_many_rounds");
}

/** 프로필 + 사용자 말과 비슷한 기억을 프롬프트 블록으로. 없거나 실패하면 빈 문자열. */
async function recallForSpeech(ctx: AgentContext): Promise<string> {
  const deadlineMs = Math.min(MEMORY_LOOKUP_MS, remainingMs(ctx) - 5_000);
  if (deadlineMs <= 0) return "";
  const [profile, hits] = await Promise.all([
    withTimeout(loadProfile(ctx), deadlineMs, ""),
    // 답하지 못한 앞 말까지 함께 찾는다(앞 말이 경험 이야기일 수 있음).
    withTimeout(
      findMemories(ctx, recallQuery(ctx.request.history, ctx.request.input), { deadlineMs, count: 3 }),
      deadlineMs,
      [],
    ),
  ]);
  console.log(`speech memory hits=${hits.length} profile=${profile ? "yes" : "no"}`);
  return formatMemoriesForPrompt(profile, hits, new Date());
}
