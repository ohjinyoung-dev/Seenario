// deno test supabase/functions/_shared/text_length_test.ts
import { assertEquals } from "jsr:@std/assert@1";
import { clipToSentence } from "./text_length.ts";

Deno.test("짧으면 공백만 정리하고 그대로 둔다", () => {
  assertEquals(clipToSentence("  밝은   공원이에요. ", 150), "밝은 공원이에요.");
});

Deno.test("길면 한도 안의 마지막 문장 끝에서 자른다", () => {
  assertEquals(clipToSentence("하나예요. 둘이에요. 셋이에요.", 12), "하나예요. 둘이에요.");
});

Deno.test("문장 끝이 없으면 마지막 띄어쓰기에서 자른다", () => {
  assertEquals(clipToSentence("아주 긴 한 문장이 끝없이 이어져요", 10), "아주 긴 한");
});
