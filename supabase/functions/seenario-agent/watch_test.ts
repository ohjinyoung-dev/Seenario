// 실행: deno test --allow-env supabase/functions/seenario-agent/watch_test.ts
import { assertEquals, assertThrows } from "jsr:@std/assert@1";
import { parseRequest } from "./request.ts";
import { AgentError } from "./types.ts";
import { MAX_WATCH_SPEECH, recentAgentLines, watchSpeech } from "./watch.ts";

Deno.test("watchSpeech: 비교에서 변화가 없으면 말이 있어도 빈 문자열", () => {
  assertEquals(watchSpeech({ changed: false, speech: "그대로예요." }, "", true), "");
});

Deno.test("watchSpeech: 비교에서 변화가 있으면 그 문장", () => {
  assertEquals(
    watchSpeech({ changed: true, speech: " 앞쪽에서  자전거가 다가오고 있어요. " }, "", true),
    "앞쪽에서 자전거가 다가오고 있어요.",
  );
});

Deno.test("watchSpeech: 비교에서 JSON을 못 받으면 조용히", () => {
  assertEquals(watchSpeech(null, "아이들이 뛰어요.", true), "");
});

Deno.test("watchSpeech: 첫 요청은 늘 지금 모습을 말한다(JSON이 아니면 글자 그대로)", () => {
  assertEquals(watchSpeech({ changed: false, speech: "잔디밭에 아무도 없어요." }, "", false), "잔디밭에 아무도 없어요.");
  assertEquals(watchSpeech(null, "잔디밭이에요.", false), "잔디밭이에요.");
});

Deno.test("watchSpeech: 너무 길면 문장 끝에서 자른다", () => {
  const first = "아이 두 명이 오른쪽으로 뛰어가고 있어요.";
  const long = first + " " + "그 뒤로 강아지가 따라가요. ".repeat(10);
  const out = watchSpeech({ changed: true, speech: long }, "", true);
  assertEquals(out.length <= MAX_WATCH_SPEECH, true);
  assertEquals(out.endsWith("."), true);
  assertEquals(out.startsWith(first), true);
});

Deno.test("recentAgentLines: 최근 에이전트 말 3개만, 사용자 말과 빈 말은 뺀다", () => {
  const history = [
    { role: "agent", text: "첫째" },
    { role: "user", text: "묘사해줘" },
    { role: "agent", text: "둘째" },
    { role: "agent", text: "  " },
    { role: "agent", text: "셋째  문장" },
    { role: "agent", text: "넷째" },
  ];
  assertEquals(recentAgentLines(history), ["둘째", "셋째 문장", "넷째"]);
  assertEquals(recentAgentLines([]), []);
  assertEquals(recentAgentLines(undefined), []);
});

const base = { input_type: "watch", image: "abc" };

Deno.test("parseRequest: watch는 빈 input을 허용하고 previous_image를 받는다", () => {
  const r = parseRequest({ ...base, input: "", previous_image: "prev" });
  assertEquals(r.input_type, "watch");
  assertEquals(r.input, "");
  assertEquals(r.previous_image, "prev");
});

Deno.test("parseRequest: watch가 아니면 previous_image를 무시한다", () => {
  const r = parseRequest({ input_type: "describe", input: "묘사해줘", image: "abc", previous_image: "prev" });
  assertEquals(r.previous_image, undefined);
});

Deno.test("parseRequest: previous_image가 너무 크면 413, 문자열이 아니면 400", () => {
  const big = "a".repeat(2_000_001);
  const e1 = assertThrows(() => parseRequest({ ...base, previous_image: big }), AgentError);
  assertEquals(e1.status, 413);
  const e2 = assertThrows(() => parseRequest({ ...base, previous_image: 1 }), AgentError);
  assertEquals(e2.status, 400);
});

Deno.test("parseRequest: speech는 여전히 빈 input이면 400", () => {
  const e = assertThrows(() => parseRequest({ input_type: "speech", input: "" }), AgentError);
  assertEquals(e.code, "input_required");
});
