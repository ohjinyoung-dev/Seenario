// DB 없이 도는 단위 테스트: deno test supabase/functions/seenario-agent/memory_test.ts

import { assertEquals } from "jsr:@std/assert@1";
import { EMBED_DIM, fitEmbedding, toPgVector } from "../_shared/embedding.ts";
import {
  endsWithQuestion,
  formatMemoriesForPrompt,
  type MemoryHit,
  normalizePlaceType,
  relativeDay,
  seasonOf,
  shouldAskQuestion,
  timeOfDayOf,
} from "./memory.ts";

Deno.test("endsWithQuestion: 물음표 뒤 따옴표·공백은 무시", () => {
  assertEquals(endsWithQuestion("요즘도 같이 산책하세요?"), true);
  assertEquals(endsWithQuestion("어느 쪽이 좋으세요?”  "), true);
  assertEquals(endsWithQuestion("어떠세요？"), true);
  assertEquals(endsWithQuestion("따뜻한 카페네요."), false);
  assertEquals(endsWithQuestion("왜? 라고 물었어요."), false);
});

Deno.test("shouldAskQuestion: 최근 agent 말 2개 중 질문이 있으면 묻지 않음", () => {
  assertEquals(shouldAskQuestion([]), true);
  assertEquals(
    shouldAskQuestion([
      { role: "agent", text: "이런 곳 자주 오세요?" },
      { role: "user", text: "응 가끔" },
      { role: "agent", text: "좋네요." },
    ]),
    false,
  );
  assertEquals(
    shouldAskQuestion([
      { role: "agent", text: "이런 곳 자주 오세요?" },
      { role: "agent", text: "좋네요." },
      { role: "agent", text: "창가가 밝아요." },
    ]),
    true,
  );
  // 사용자 말의 물음표는 상관없음
  assertEquals(shouldAskQuestion([{ role: "user", text: "여기 어디야?" }]), true);
});

Deno.test("seasonOf / timeOfDayOf: 한국 시간 기준", () => {
  // 2026-11-30 15:30 UTC = 2026-12-01 00:30 KST → 겨울, 밤
  const d = new Date("2026-11-30T15:30:00Z");
  assertEquals(seasonOf(d), "winter");
  assertEquals(timeOfDayOf(d), "night");
  assertEquals(seasonOf(new Date("2026-04-10T03:00:00Z")), "spring");
  assertEquals(timeOfDayOf(new Date("2026-04-10T03:00:00Z")), "afternoon"); // 12:00 KST
  assertEquals(timeOfDayOf(new Date("2026-04-10T00:00:00Z")), "morning"); // 09:00 KST
  assertEquals(timeOfDayOf(new Date("2026-04-10T09:00:00Z")), "evening"); // 18:00 KST
});

Deno.test("relativeDay: 한국 날짜 기준", () => {
  const now = new Date("2026-12-04T03:00:00Z"); // 12:00 KST
  assertEquals(relativeDay("2026-12-04T01:00:00Z", now), "오늘");
  assertEquals(relativeDay("2026-12-03T14:59:00Z", now), "어제"); // 12-03 23:59 KST
  assertEquals(relativeDay("2026-12-03T15:00:00Z", now), "오늘"); // 12-04 00:00 KST
  assertEquals(relativeDay("2026-12-01T03:00:00Z", now), "3일 전");
  assertEquals(relativeDay("2026-11-20T03:00:00Z", now), "2주 전");
  assertEquals(relativeDay("2026-10-25T03:00:00Z", now), "지난달");
  assertEquals(relativeDay("2026-08-01T03:00:00Z", now), "4달 전");
  assertEquals(relativeDay("2025-11-01T03:00:00Z", now), "1년 전");
});

Deno.test("formatMemoriesForPrompt", () => {
  const now = new Date("2026-12-04T03:00:00Z");
  const hits: MemoryHit[] = [
    {
      id: "1",
      kind: "story",
      description: "사용자는 어릴 때 동생과 공원에 자주 갔다",
      place_type: null,
      mood: "그리움",
      created_at: "2026-11-20T03:00:00Z",
      similarity: 0.8,
    },
    {
      id: "2",
      kind: "visit",
      description: "분수가 있는 넓은 공원",
      place_type: "park",
      mood: null,
      created_at: "2026-12-03T03:00:00Z",
      similarity: 0.78,
    },
  ];
  assertEquals(formatMemoriesForPrompt("", [], now), "");
  assertEquals(
    formatMemoriesForPrompt("조용한 곳을 좋아함", hits, now),
    [
      "이 사용자에 대한 메모: 조용한 곳을 좋아함",
      "지금과 관련 있어 보이는 기억:",
      "- (2주 전, 들려준 이야기) 사용자는 어릴 때 동생과 공원에 자주 갔다",
      "- (어제, 다녀간 곳) 분수가 있는 넓은 공원",
    ].join("\n"),
  );
});

Deno.test("fitEmbedding: 768로 자르고 길이 1로 맞춤", () => {
  assertEquals(fitEmbedding([1, 2, 3]), null);
  assertEquals(fitEmbedding("x"), null);
  const long = Array.from({ length: 3072 }, (_, i) => (i < EMBED_DIM ? 1 : 5));
  const fitted = fitEmbedding(long)!;
  assertEquals(fitted.length, EMBED_DIM);
  const norm = Math.sqrt(fitted.reduce((s, v) => s + v * v, 0));
  assertEquals(Math.abs(norm - 1) < 1e-9, true);
  assertEquals(fitEmbedding(new Array(EMBED_DIM).fill(0)), null);
  assertEquals(toPgVector([0.5, -1]), "[0.5,-1]");
});

Deno.test("normalizePlaceType: 영문 소문자 한 단어만 남긴다", () => {
  assertEquals(normalizePlaceType("park"), "park");
  assertEquals(normalizePlaceType(" Beach "), "beach");
  assertEquals(normalizePlaceType("home/office (desktop area related context, but as"), "home");
  assertEquals(normalizePlaceType("train_station"), "train_station");
  assertEquals(normalizePlaceType("집"), null);
  assertEquals(normalizePlaceType(""), null);
  assertEquals(normalizePlaceType(undefined), null);
});
