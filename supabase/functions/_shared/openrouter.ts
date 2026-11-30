// OpenRouter chat completions 호출 공용 코드 (seenario-agent에서 쓴다).
// - 사용자가 고른 무료 모델(짧은 이름 → OpenRouter 모델 ID)로 부른다. gemini와 gemma는 gemini.ts(우리 Gemini 키)를 쓰고,
//   OpenRouter는 nemotron에만 쓴다(젬마는 OpenRouter 무료 공용 한도에 늘 걸려서 Gemini API로 직접 부른다).
// - API 키는 Edge Function secret OPENROUTER_API_KEY에만 둔다. 앱에는 절대 넣지 않고, 로그에도 남기지 않는다.
// - 짧은 이름마다 모델 ID를 앞에서부터 먼저 부를 순서로 둔다. 앞 모델이 막히면(429 등) OpenRouter가 다음 모델로
//   넘겨 준다(요청의 models 목록). 무료 모델은 제공자 쪽 공용 한도에 자주 걸려서 예비를 둔다.
// - 모델 ID는 secret OPENROUTER_MODELS(예: "nemotron=nvidia/nemotron-3.5-super-vl:free|다른모델")
//   로 바꿀 수 있다. 앱이 보내는 짧은 이름(nemotron)은 바꾸지 않는다. 목록에 없는 이름은 무시한다.
// - 요청·응답 형식은 OpenAI 호환(messages, tools, tool_calls)이다.

/** 앱이 보낼 수 있는 모델 이름. gemini는 기존 Gemini 경로. */
export const MODEL_CHOICES = ["gemini", "gemma", "nemotron"] as const;
export type ModelChoice = typeof MODEL_CHOICES[number];
/** OpenRouter로 부르는 모델. */
export type OpenRouterChoice = "nemotron";
/** 기본(gemini)이 아닌 모델. 실패하면 Gemini로 대신 답한다. */
export type AltChoice = Exclude<ModelChoice, "gemini">;

/** 2026-11 OpenRouter 기준 이미지 입력을 받는 무료(:free) 모델. 앞에서부터 먼저 부른다. */
export const DEFAULT_OPENROUTER_MODELS: Record<OpenRouterChoice, string[]> = {
  nemotron: ["nvidia/nemotron-3.5-super-vl:free"],
};

/** 사용자에게 들려줄 모델 이름. */
export const MODEL_LABELS: Record<ModelChoice, string> = {
  gemini: "제미나이",
  gemma: "젬마",
  nemotron: "네모트론",
};

/** 모르는 값이나 빈 값이면 gemini. */
export function parseModelChoice(value: unknown): ModelChoice {
  return typeof value === "string" && (MODEL_CHOICES as readonly string[]).includes(value)
    ? value as ModelChoice
    : "gemini";
}

/** secret OPENROUTER_MODELS 값으로 기본 모델 ID를 덮어쓴다. 형식이 틀린 항목과 모르는 이름은 무시한다. */
export function parseModelOverrides(raw: string | undefined): Record<OpenRouterChoice, string[]> {
  const out = { ...DEFAULT_OPENROUTER_MODELS };
  for (const item of (raw ?? "").split(",")) {
    const [name, value] = item.split("=").map((s) => s.trim());
    const ids = (value ?? "").split("|").map((s) => s.trim()).filter((s, i, all) => s && all.indexOf(s) === i);
    if (name && ids.length > 0 && name in out) out[name as OpenRouterChoice] = ids;
  }
  return out;
}

const API_KEY = Deno.env.get("OPENROUTER_API_KEY")?.trim() ?? "";
const MODEL_IDS = parseModelOverrides(Deno.env.get("OPENROUTER_MODELS"));

/** OpenRouter 키가 있는지. 없으면 고른 모델 대신 바로 Gemini로 처리한다. */
export const HAS_OPENROUTER_KEY = API_KEY.length > 0;

/** 먼저 부를 순서대로 모델 ID들. */
export function openRouterModelIds(choice: OpenRouterChoice): string[] {
  return MODEL_IDS[choice];
}

// ---------------------------------------------------------------------------
// 메시지 형식
// ---------------------------------------------------------------------------

export type ContentPart =
  | { type: "text"; text: string }
  | { type: "image_url"; image_url: { url: string } };

export type ToolCall = { id: string; type: "function"; function: { name: string; arguments: string } };

export type ChatMessage =
  | { role: "system"; content: string }
  | { role: "user"; content: string | ContentPart[] }
  | { role: "assistant"; content: string | null; tool_calls?: ToolCall[] }
  | { role: "tool"; tool_call_id: string; content: string };

/** base64 JPEG를 image_url 파트로. */
export function imagePart(base64Jpeg: string): ContentPart {
  return { type: "image_url", image_url: { url: `data:image/jpeg;base64,${base64Jpeg}` } };
}

/**
 * Gemini 스키마(type: "OBJECT", "STRING" 등 대문자)를 JSON Schema(소문자)로 바꾼다.
 * 도구 선언과 응답 형식 설명을 Gemini와 같이 쓰기 위해서다.
 */
export function toJsonSchema(schema: unknown): unknown {
  if (Array.isArray(schema)) return schema.map(toJsonSchema);
  if (typeof schema !== "object" || schema === null) return schema;
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(schema)) {
    if (k === "type" && typeof v === "string") out[k] = v.toLowerCase();
    else if (k === "properties" && typeof v === "object" && v !== null) {
      out[k] = Object.fromEntries(Object.entries(v).map(([name, s]) => [name, toJsonSchema(s)]));
    } else out[k] = toJsonSchema(v);
  }
  return out;
}

/** Gemini 함수 선언({ name, description, parameters? })을 OpenAI tools 형식으로. */
export function toOpenAiTools(declarations: { name: string; description?: string; parameters?: unknown }[]) {
  return declarations.map((d) => ({
    type: "function" as const,
    function: {
      name: d.name,
      ...(d.description ? { description: d.description } : {}),
      parameters: d.parameters ? toJsonSchema(d.parameters) : { type: "object", properties: {} },
    },
  }));
}

/**
 * Gemini 스키마로 답의 모양을 예시 글자로 만든다. 예: {"speech": "<글>", "tags": [<a, b 중에서 고른 글자들>]}
 * JSON Schema를 그대로 보여 주면 그 구조(type, properties)를 흉내 내 답하는 모델이 있어서 예시 모양으로 보여 준다.
 */
export function jsonShape(schema: any): string {
  const type = String(schema?.type ?? "").toUpperCase();
  if (type === "OBJECT") {
    const fields = Object.entries(schema.properties ?? {}).map(([k, v]) => `"${k}": ${jsonShape(v)}`);
    return `{${fields.join(", ")}}`;
  }
  if (type === "ARRAY") {
    const enumValues = schema.items?.enum;
    return Array.isArray(enumValues) ? `[<${enumValues.join(", ")} 중에서 고른 글자들>]` : `[${jsonShape(schema.items)}]`;
  }
  if (Array.isArray(schema?.enum)) return `<${schema.enum.join(", ")} 중 하나>`;
  return type === "STRING" ? `"<글>"` : "<값>";
}

/**
 * JSON으로만 답하라는 지시. 무료 모델은 json_schema 엄격 모드를 지원하지 않는 것도 있어서
 * response_format json_object와 함께 프롬프트로도 모양을 알려 준다. 값 검사는 받는 쪽에서 한다.
 */
export function jsonOnlyInstruction(schema: unknown): string {
  return "반드시 아래 모양의 JSON 객체 하나로만 답해. 코드 블록이나 다른 글자는 붙이지 마.\n" + jsonShape(schema);
}

/**
 * 모델이 JSON Schema 모양을 흉내 내 {"type": "object", "properties": {...값...}}으로 답했으면 properties 안의 값을 꺼낸다.
 * 그 밖에는 그대로 돌려준다.
 */
export function unwrapSchemaEcho(parsed: any): any {
  if (
    parsed && typeof parsed === "object" && parsed.type === "object" && typeof parsed.properties === "object" &&
    parsed.properties !== null && !("speech" in parsed) && !("tags" in parsed)
  ) {
    return parsed.properties;
  }
  return parsed;
}

// ---------------------------------------------------------------------------
// 호출
// ---------------------------------------------------------------------------

export type ChatRequest = {
  messages: ChatMessage[];
  tools?: ReturnType<typeof toOpenAiTools>;
  toolChoice?: "auto" | "none";
  /** true면 response_format json_object. */
  jsonMode?: boolean;
  maxTokens?: number;
};

export type ChatResult = {
  model: string;
  /** 첫 선택지의 assistant 메시지. 실패하면 null. */
  message: { content: string | null; tool_calls?: ToolCall[] } | null;
  status: number | "timeout" | "aborted" | "no_key";
  ms: number;
};

// 생각(reasoning) 모델은 생각에도 토큰을 쓰므로 넉넉히 둔다(답 자체는 짧다).
const DEFAULT_MAX_TOKENS = 1_500;
// 생각은 짧게 하고, 생각 내용은 돌려받지 않는다. 생각만 하다 한도에 걸려 답이 비는 것을 막는다.
const REASONING = { effort: "low", exclude: true };

/** 응답 본문에서 첫 assistant 메시지를 꺼낸다. 형식이 다르면 null. */
export function firstMessage(data: any): ChatResult["message"] {
  const message = data?.choices?.[0]?.message;
  if (!message || typeof message !== "object") return null;
  const content = typeof message.content === "string" ? message.content : null;
  const toolCalls = Array.isArray(message.tool_calls)
    ? message.tool_calls.filter((c: any) => typeof c?.function?.name === "string")
    : undefined;
  return { content, ...(toolCalls && toolCalls.length > 0 ? { tool_calls: toolCalls } : {}) };
}

/** 글자 응답. 생각 태그(<think>…</think>)가 섞여 오는 모델도 있어서 뺀다. */
export function messageText(message: ChatResult["message"]): string {
  return (message?.content ?? "").replace(/<think>[\s\S]*?<\/think>/g, "").trim();
}

/** OpenRouter에 한 번 요청한다. 다른 모델로 넘어가지 않는다(실패하면 부르는 쪽이 Gemini로 대신 처리). */
export async function callOpenRouter(choice: OpenRouterChoice, request: ChatRequest, deadlineMs: number): Promise<ChatResult> {
  const models = openRouterModelIds(choice);
  let model = models[0];
  const started = Date.now();
  if (!HAS_OPENROUTER_KEY) return { model, message: null, status: "no_key", ms: 0 };
  const body = {
    // OpenRouter 최대 3개. 앞 모델이 막히면 다음 모델로 넘겨 준다.
    models: models.slice(0, 3),
    messages: request.messages,
    max_tokens: request.maxTokens ?? DEFAULT_MAX_TOKENS,
    reasoning: REASONING,
    ...(request.tools && request.tools.length > 0
      ? { tools: request.tools, tool_choice: request.toolChoice ?? "auto" }
      : {}),
    ...(request.jsonMode ? { response_format: { type: "json_object" } } : {}),
  };
  try {
    const res = await fetch("https://openrouter.ai/api/v1/chat/completions", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Authorization": `Bearer ${API_KEY}`,
        "X-Title": "Seenario",
      },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(Math.max(1, deadlineMs)),
    });
    const ms = Date.now() - started;
    if (!res.ok) {
      console.error("OpenRouter error", models.join("|"), res.status, `${ms}ms`, (await res.text()).slice(0, 300));
      return { model, message: null, status: res.status, ms };
    }
    const data = await res.json();
    // OpenRouter는 200 안에 error를 넣어 보내기도 한다(제공자 오류).
    if (data?.error) {
      console.error("OpenRouter error body", model, `${ms}ms`, JSON.stringify(data.error).slice(0, 300));
      return { model, message: null, status: Number(data.error.code) || 502, ms };
    }
    // 실제로 답한 모델(예비 모델일 수 있음).
    if (typeof data?.model === "string") model = data.model;
    const message = firstMessage(data);
    const finish = data?.choices?.[0]?.finish_reason ?? "?";
    const tokens = data?.usage?.completion_tokens ?? "?";
    console.log("OpenRouter ok", model, `${ms}ms`, `provider=${data?.provider ?? "?"}`, `finish=${finish}`, `tokens=${tokens}`);
    if (!messageText(message) && !message?.tool_calls) {
      // 빈 답이면 이유를 남긴다(글자는 남기지 않음).
      const reasoningTokens = data?.usage?.completion_tokens_details?.reasoning_tokens ?? "?";
      console.error("OpenRouter empty content", model, `finish=${finish}`, `reasoning_tokens=${reasoningTokens}`);
    }
    return { model, message, status: res.status, ms };
  } catch (e) {
    const ms = Date.now() - started;
    const timedOut = e instanceof DOMException && e.name === "TimeoutError";
    console.error("OpenRouter failed", model, timedOut ? "timeout" : "aborted", `${ms}ms`);
    return { model, message: null, status: timedOut ? "timeout" : "aborted", ms };
  }
}
