// 실행: deno test supabase/functions/seenario-agent/prompts_test.ts
import { assert, assertStringIncludes } from "jsr:@std/assert@1";
import { briefDescribeInstruction, DESCRIBE_ONLY_RULE, describeInstruction, systemPrompt } from "./prompts.ts";

const MODE_TIP = "'환경음 켜', '배경음 켜', '소리 꺼'";

Deno.test("systemPrompt: 묘사용에는 모드 바꾸는 법 안내가 없다(엽서 글에 섞이지 않게)", () => {
  for (const mode of ["off", "ambient", "music"] as const) {
    assert(!systemPrompt(mode, true, true).includes(MODE_TIP), mode);
  }
});

Deno.test("systemPrompt: 대화용에는 모드 바꾸는 법 안내가 그대로 있다", () => {
  assertStringIncludes(systemPrompt("off", true), MODE_TIP);
  assertStringIncludes(systemPrompt("ambient", false), MODE_TIP);
});

Deno.test("describe 지시: 모든 모드에서 묘사만 넣으라고 한다", () => {
  for (const soundOn of [true, false]) {
    assertStringIncludes(describeInstruction(soundOn), DESCRIBE_ONLY_RULE);
    assertStringIncludes(briefDescribeInstruction(soundOn), DESCRIBE_ONLY_RULE);
  }
});
