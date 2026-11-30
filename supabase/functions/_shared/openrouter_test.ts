import { assertEquals } from "jsr:@std/assert@1";
import {
  DEFAULT_OPENROUTER_MODELS,
  firstMessage,
  jsonShape,
  messageText,
  parseModelChoice,
  parseModelOverrides,
  toJsonSchema,
  toOpenAiTools,
  unwrapSchemaEcho,
} from "./openrouter.ts";
import { parseModelList } from "./gemini.ts";
import { fallbackNotice, subjectParticle } from "../seenario-agent/router.ts";

Deno.test("parseModelChoice: 아는 이름만, 나머지는 gemini", () => {
  assertEquals(parseModelChoice("gemma"), "gemma");
  assertEquals(parseModelChoice("nemotron"), "nemotron");
  assertEquals(parseModelChoice("gemini"), "gemini");
  assertEquals(parseModelChoice("gpt"), "gemini");
  assertEquals(parseModelChoice(undefined), "gemini");
  assertEquals(parseModelChoice(3), "gemini");
});

Deno.test("parseModelOverrides: secret으로 모델 ID 덮어쓰기", () => {
  assertEquals(parseModelOverrides(undefined), DEFAULT_OPENROUTER_MODELS);
  // gemma는 OpenRouter로 부르지 않으므로 무시한다.
  assertEquals(parseModelOverrides(" gemma = x , unknown=x, bad"), DEFAULT_OPENROUTER_MODELS);
  assertEquals(parseModelOverrides("nemotron=a | b | a |"), { ...DEFAULT_OPENROUTER_MODELS, nemotron: ["a", "b"] });
});

Deno.test("toJsonSchema: Gemini 대문자 타입을 소문자로", () => {
  const out = toJsonSchema({
    type: "OBJECT",
    properties: { type: { type: "STRING" }, tags: { type: "ARRAY", items: { type: "STRING", enum: ["a"] } } },
    required: ["tags"],
  });
  assertEquals(out, {
    type: "object",
    properties: { type: { type: "string" }, tags: { type: "array", items: { type: "string", enum: ["a"] } } },
    required: ["tags"],
  });
});

Deno.test("toOpenAiTools: parameters가 없으면 빈 object", () => {
  const tools = toOpenAiTools([{ name: "stop_sound", description: "멈춤" }]);
  assertEquals(tools, [{
    type: "function",
    function: { name: "stop_sound", description: "멈춤", parameters: { type: "object", properties: {} } },
  }]);
});

Deno.test("firstMessage / messageText: 글자와 tool_calls 꺼내기", () => {
  const msg = firstMessage({
    choices: [{
      message: {
        content: "<think>음</think> 안녕하세요 ",
        tool_calls: [{ id: "1", type: "function", function: { name: "pick_sound", arguments: "{}" } }, { bad: 1 }],
      },
    }],
  });
  assertEquals(messageText(msg), "안녕하세요");
  assertEquals(msg?.tool_calls?.length, 1);
  assertEquals(firstMessage({}), null);
  assertEquals(firstMessage({ choices: [{ message: { content: null } }] }), { content: null });
});

Deno.test("fallbackNotice: 받침에 맞는 조사", () => {
  assertEquals(subjectParticle("젬마"), "가");
  assertEquals(subjectParticle("네모트론"), "이");
  assertEquals(fallbackNotice("gemma"), "젬마가 응답하지 않아 제미나이로 답했어요.");
  assertEquals(fallbackNotice("nemotron"), "네모트론이 응답하지 않아 제미나이로 답했어요.");
});

Deno.test("parseModelList: 쉼표 목록, 빈 값·중복 제거", () => {
  assertEquals(parseModelList(" gemma-4-31b-it , ,gemma-4-26b-a4b-it,gemma-4-31b-it"), ["gemma-4-31b-it", "gemma-4-26b-a4b-it"]);
});

Deno.test("jsonShape: 스키마 대신 예시 모양", () => {
  const shape = jsonShape({
    type: "OBJECT",
    properties: {
      speech: { type: "STRING" },
      tags: { type: "ARRAY", items: { type: "STRING", enum: ["calm", "night"] } },
    },
  });
  assertEquals(shape, `{"speech": "<글>", "tags": [<calm, night 중에서 고른 글자들>]}`);
});

Deno.test("unwrapSchemaEcho: 스키마 모양을 흉내 낸 답에서 값 꺼내기", () => {
  assertEquals(
    unwrapSchemaEcho({ type: "object", properties: { speech: "바닥에 전선이 있어요." }, required: ["speech"] }),
    { speech: "바닥에 전선이 있어요." },
  );
  assertEquals(unwrapSchemaEcho({ speech: "그대로" }), { speech: "그대로" });
  assertEquals(unwrapSchemaEcho(null), null);
});
