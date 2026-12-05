// 실행: deno test supabase/functions/seenario-agent/conversation_test.ts
import { assertEquals } from "jsr:@std/assert@1";
import { buildContents, recallQuery, trailingUserTexts } from "./conversation.ts";
import type { HistoryItem } from "./types.ts";

const u = (text: string): HistoryItem => ({ role: "user", text });
const a = (text: string): HistoryItem => ({ role: "agent", text });
const IMAGE = { inline_data: { mime_type: "image/jpeg", data: "x" } };

Deno.test("buildContents: 평소 대화는 그대로 번갈아 보낸다", () => {
  assertEquals(buildContents([u("묘사해줘"), a("카페예요.")], "의자 색깔 뭐야", [IMAGE]), [
    { role: "user", parts: [{ text: "묘사해줘" }] },
    { role: "model", parts: [{ text: "카페예요." }] },
    { role: "user", parts: [{ text: "의자 색깔 뭐야" }, IMAGE] },
  ]);
});

Deno.test("buildContents: 답하지 못한 앞 말은 지금 말과 한 차례로 묶는다", () => {
  const contents = buildContents([a("카페예요."), u("묘사해줘")], "앞에 뭐 있어", [IMAGE]);
  assertEquals(contents, [
    { role: "model", parts: [{ text: "카페예요." }] },
    { role: "user", parts: [{ text: "먼저 한 말: 묘사해줘\n이어서 한 말: 앞에 뭐 있어" }, IMAGE] },
  ]);
});

Deno.test("buildContents: 두 번 끊겨도 세 말을 순서대로 묶는다", () => {
  const contents = buildContents([u("저거 뭐야"), u("아니 왼쪽")], "그 옆에 있는 거");
  assertEquals(contents, [
    { role: "user", parts: [{ text: "먼저 한 말: 저거 뭐야\n이어서 한 말: 아니 왼쪽\n이어서 한 말: 그 옆에 있는 거" }] },
  ]);
});

Deno.test("buildContents: 이미 답한 지난 묶음도 user가 연달아 오지 않게 묶는다", () => {
  const contents = buildContents([u("묘사해줘"), u("앞에 뭐 있어"), a("의자가 있어요.")], "고마워");
  assertEquals(contents.map((c) => c.role), ["user", "model", "user"]);
  assertEquals(contents[0].parts, [{ text: "먼저 한 말: 묘사해줘\n이어서 한 말: 앞에 뭐 있어" }]);
});

Deno.test("trailingUserTexts / recallQuery: 끝에 남은 사용자 말만 함께 찾는다", () => {
  const history = [u("예전에"), a("네."), u("할머니랑 여기 왔었어")];
  assertEquals(trailingUserTexts(history), ["할머니랑 여기 왔었어"]);
  assertEquals(recallQuery(history, "그때 겨울이었어"), "할머니랑 여기 왔었어 그때 겨울이었어");
  assertEquals(recallQuery([u("a"), a("b")], "c"), "c");
});
