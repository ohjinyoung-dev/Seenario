// speech(OpenRouter 모델): speech.ts의 converse()와 같은 규칙을 OpenAI 형식으로 처리한다.
// 생각 → 도구 사용 → 판단을 최대 MAX_ROUNDS번 반복한 뒤 문장으로 답한다.
// 소리 모드가 켜져 있으면 pick_sound/stop_sound 도구를 주고, 도구 실행은 sound_tools.ts의 runSoundTool을 그대로 쓴다.
// 실패하면 AgentError를 던지고, router.ts가 Gemini(converse)로 처음부터 다시 처리한다.

import {
  callOpenRouter,
  type ChatMessage,
  type ContentPart,
  imagePart,
  messageText,
  type OpenRouterChoice,
  toOpenAiTools,
} from "../_shared/openrouter.ts";
import type { SoundMode } from "../_shared/sound_pick.ts";
import { POLITE_REMINDER, speechInstruction, systemPrompt } from "./prompts.ts";
import { runSoundTool, SOUND_TOOL_DECLARATIONS } from "./sound_tools.ts";
import { type AgentAction, type AgentContext, AgentError, type AgentResponse, remainingMs } from "./types.ts";

/** 모델 호출 최대 횟수. 마지막 호출은 도구 없이 반드시 문장으로 끝낸다. */
const MAX_ROUNDS = 3;
/** 남은 시간이 이보다 적으면 다음 라운드를 시작하지 않는다. */
const MIN_ROUND_MS = 1_500;

const TOOLS = toOpenAiTools(SOUND_TOOL_DECLARATIONS);

/** 도구 인자(JSON 글자)를 객체로. 잘못되면 빈 객체. */
function parseArgs(raw: string): Record<string, unknown> {
  try {
    const value = JSON.parse(raw || "{}");
    return typeof value === "object" && value !== null && !Array.isArray(value) ? value : {};
  } catch {
    return {};
  }
}

export async function converseOpenRouter(choice: OpenRouterChoice, ctx: AgentContext): Promise<AgentResponse> {
  const { request } = ctx;
  const hasImage = !!request.image;
  const soundOn = request.sound_mode !== "off";

  const messages: ChatMessage[] = [
    { role: "system", content: systemPrompt(request.sound_mode, hasImage) + "\n\n" + speechInstruction(soundOn) },
    ...request.history.map((h): ChatMessage =>
      h.role === "agent" ? { role: "assistant", content: h.text } : { role: "user", content: h.text }
    ),
  ];
  // 사용자 말 뒤에 말투 다짐을 붙인다(대화 기록에는 남지 않는다).
  const userContent: ContentPart[] = [{ type: "text", text: `${request.input}\n\n(${POLITE_REMINDER})` }];
  if (hasImage) userContent.push(imagePart(request.image!));
  messages.push({ role: "user", content: userContent });

  const actions: AgentAction[] = [];

  for (let round = 1; round <= MAX_ROUNDS; round++) {
    const left = remainingMs(ctx);
    if (left < MIN_ROUND_MS) throw new AgentError(504, "timeout");
    const last = round === MAX_ROUNDS;

    const result = await callOpenRouter(choice, {
      messages,
      // 마지막 라운드는 도구를 못 쓰게 해서 반드시 문장으로 답하게 한다.
      ...(soundOn ? { tools: TOOLS, toolChoice: last ? "none" as const : "auto" as const } : {}),
    }, left);
    if (!result.message) throw new AgentError(502, "openrouter_failed");

    const calls = result.message.tool_calls ?? [];
    console.log(
      `round ${round} model=${result.model} ms=${result.ms} calls=${JSON.stringify(calls.map((c) => c.function.name))}`,
    );

    // 마지막 라운드에서 모델이 규칙을 어기고 도구를 불러도 더 돌지 않고 글자만 쓴다.
    if (calls.length === 0 || !soundOn || last) {
      const speech = messageText(result.message);
      if (!speech) throw new AgentError(502, "empty_response");
      return { speech, display: speech, actions };
    }

    messages.push({ role: "assistant", content: result.message.content, tool_calls: calls });
    for (const call of calls) {
      const output = await runSoundTool(
        ctx,
        request.sound_mode as SoundMode,
        call.function.name,
        parseArgs(call.function.arguments),
        actions,
      );
      messages.push({ role: "tool", tool_call_id: call.id, content: JSON.stringify(output) });
    }
  }
  // 마지막 라운드에서 항상 return하므로 여기까지 오지 않는다.
  throw new AgentError(502, "too_many_rounds");
}
