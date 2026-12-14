import { assertEquals } from "jsr:@std/assert@1";
import { KNOWN_THINKING, withThinking } from "./gemini.ts";

const body = {
  contents: [{ role: "user", parts: [{ text: "안녕" }] }],
  generationConfig: { maxOutputTokens: 100, thinkingConfig: { thinkingLevel: "minimal" } },
};

Deno.test("gemini-3.8-flash는 처음부터 low로 보낸다", () => {
  assertEquals(KNOWN_THINKING["gemini-3.8-flash"], "low");
});

Deno.test("다른 모델은 미리 정해 두지 않는다(요청한 단계 그대로)", () => {
  for (const model of ["gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.6-flash"]) {
    assertEquals(KNOWN_THINKING[model], undefined);
  }
});

Deno.test("low는 생각 단계만 low로 바꾸고 나머지 설정은 둔다", () => {
  const sent = JSON.parse(withThinking(body, "low"));
  assertEquals(sent.generationConfig, { maxOutputTokens: 100, thinkingConfig: { thinkingLevel: "low" } });
  assertEquals(sent.contents, body.contents);
});

Deno.test("as_is는 그대로, none은 생각 설정만 뺀다", () => {
  assertEquals(JSON.parse(withThinking(body, "as_is")), body);
  assertEquals(JSON.parse(withThinking(body, "none")).generationConfig, { maxOutputTokens: 100 });
});
