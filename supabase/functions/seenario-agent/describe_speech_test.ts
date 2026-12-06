// deno test supabase/functions/seenario-agent/describe_speech_test.ts
import { assertEquals } from "jsr:@std/assert@1";
import { describeSpeech, RETAKE_NOTE } from "./prompts.ts";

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
