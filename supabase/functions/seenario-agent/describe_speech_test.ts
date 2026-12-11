// deno test supabase/functions/seenario-agent/describe_speech_test.ts
import { assertEquals } from "jsr:@std/assert@1";
import { SCREEN_MAX_CHARS } from "../_shared/text_length.ts";
import { describeSpeech, fitDescription, RETAKE_NOTE } from "./prompts.ts";

Deno.test("흐린 사진이면 묘사 뒤에 다시 찍기 안내를 붙이고 질문은 붙이지 않는다", () => {
  assertEquals(describeSpeech("어두운 방이에요.", "여기 자주 오세요?", true), `어두운 방이에요. ${RETAKE_NOTE}`);
});

Deno.test("흐리지 않으면 질문이 있을 때만 붙인다", () => {
  assertEquals(describeSpeech("밝은 공원이에요.", "여기 자주 오세요?", false), "밝은 공원이에요. 여기 자주 오세요?");
  assertEquals(describeSpeech("밝은 공원이에요.", "", false), "밝은 공원이에요.");
});

Deno.test("다시 찍기 안내는 물음표로 끝나지 않는다(대답 듣기를 켜지 않음)", () => {
  assertEquals(RETAKE_NOTE.trim().endsWith("?"), false);
});

Deno.test("묘사+질문이 화면 한도를 넘으면 질문을 뺀다", () => {
  const desc = "가".repeat(185) + ".";
  assertEquals(describeSpeech(desc, "여기 자주 오세요?", false), desc);
});

Deno.test("흐린 사진은 안내 자리를 남기고 묘사를 잘라 전체가 화면 한도 안이다", () => {
  const long = "어두운 방이에요. ".repeat(20);
  const speech = describeSpeech(fitDescription(long, true), "", true);
  assertEquals(speech.endsWith(RETAKE_NOTE), true);
  assertEquals(speech.length <= SCREEN_MAX_CHARS, true);
});

Deno.test("흐리지 않으면 묘사를 화면 한도 안에서 자른다", () => {
  assertEquals(fitDescription("밝은 공원이에요. ".repeat(20), false).length <= SCREEN_MAX_CHARS, true);
});
