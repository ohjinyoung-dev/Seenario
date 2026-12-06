// 개인화 메모리: 다녀간 곳(visit)과 들려준 이야기(story)를 글 + 임베딩으로 저장하고, 의미가 비슷한 기억을 찾는다.
// - 사진은 저장하지 않는다. 글만 memories.description에 저장한다.
// - 모든 DB 호출은 사용자 토큰 클라이언트(ctx.supabase)로 하므로 RLS가 본인 행만 보게 한다.
// - 실패해도 요청은 계속한다(기억 없이 답한다). 로그에 기억 글은 남기지 않는다.

import { EMBED_DIM, embedText, type EmbedTask, toPgVector } from "../_shared/embedding.ts";
import type { AgentContext, HistoryItem } from "./types.ts";

/** 이 시간 안에 비슷한 방문이 이미 있으면 새로 저장하지 않는다. */
export const VISIT_DEDUPE_MS = 30 * 60 * 1000;
/** 같은 곳으로 볼 방문 비슷도. */
export const VISIT_DEDUPE_SIMILARITY = 0.9;
/** 기억을 꺼낼 때의 최소 비슷도. 넘지 못하면 억지로 연결하지 않는다. */
export const RECALL_MIN_SIMILARITY = 0.75;
export const PROFILE_MAX_LENGTH = 500;
export const MEMORY_TEXT_MAX_LENGTH = 300;

export type MemoryKind = "visit" | "story";

export type MemoryHit = {
  id: string;
  kind: MemoryKind;
  description: string;
  place_type: string | null;
  mood: string | null;
  created_at: string;
  similarity: number;
};

export type SceneInfo = { summary: string; placeType?: string; mood?: string };

// ---------------------------------------------------------------------------
// 순수 함수 (memory_test.ts)
// ---------------------------------------------------------------------------

/** 문장이 질문으로 끝나는지(물음표 뒤 따옴표·괄호·공백은 무시). */
export function endsWithQuestion(text: string): boolean {
  return /[?？]["'”’)\]\s]*$/.test(text.trim());
}

/** 최근 agent 말 2개 중 하나라도 질문이었으면 이번에는 묻지 않는다(연속 질문 방지). */
export function shouldAskQuestion(history: HistoryItem[]): boolean {
  const recentAgent = history.filter((h) => h.role === "agent").slice(-2);
  return !recentAgent.some((h) => endsWithQuestion(h.text));
}

/** 한국 시간 기준 날짜 정보. */
function kst(date: Date): Date {
  return new Date(date.getTime() + 9 * 60 * 60 * 1000);
}

export function seasonOf(date: Date): "spring" | "summer" | "autumn" | "winter" {
  const month = kst(date).getUTCMonth() + 1;
  if (month >= 3 && month <= 5) return "spring";
  if (month >= 6 && month <= 8) return "summer";
  if (month >= 9 && month <= 11) return "autumn";
  return "winter";
}

export function timeOfDayOf(date: Date): "morning" | "afternoon" | "evening" | "night" {
  const hour = kst(date).getUTCHours();
  if (hour >= 5 && hour < 12) return "morning";
  if (hour >= 12 && hour < 17) return "afternoon";
  if (hour >= 17 && hour < 21) return "evening";
  return "night";
}

/** "오늘", "어제", "3일 전", "2주 전", "지난달", "5달 전", "1년 전" (한국 날짜 기준). */
export function relativeDay(createdAt: string, now: Date): string {
  const dayOf = (d: Date) => Math.floor(kst(d).getTime() / 86_400_000);
  const days = dayOf(now) - dayOf(new Date(createdAt));
  if (days <= 0) return "오늘";
  if (days === 1) return "어제";
  if (days < 7) return `${days}일 전`;
  if (days < 30) return `${Math.floor(days / 7)}주 전`;
  if (days < 60) return "지난달";
  if (days < 365) return `${Math.floor(days / 30)}달 전`;
  return `${Math.floor(days / 365)}년 전`;
}

/** 프롬프트에 넣을 기억 블록. 프로필도 기억도 없으면 빈 문자열. */
export function formatMemoriesForPrompt(profile: string, memories: MemoryHit[], now: Date): string {
  const lines: string[] = [];
  if (profile.trim()) lines.push(`이 사용자에 대한 메모: ${profile.trim()}`);
  if (memories.length > 0) {
    lines.push("지금과 관련 있어 보이는 기억:");
    for (const m of memories) {
      const label = m.kind === "visit" ? "다녀간 곳" : "들려준 이야기";
      lines.push(`- (${relativeDay(m.created_at, now)}, ${label}) ${m.description}`);
    }
  }
  return lines.join("\n");
}

// ---------------------------------------------------------------------------
// DB
// ---------------------------------------------------------------------------

/** [ms] 안에 끝나지 않거나 실패하면 [fallback]. 원래 작업은 취소하지 않는다. */
export async function withTimeout<T>(task: Promise<T>, ms: number, fallback: T): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<T>((resolve) => {
    timer = setTimeout(() => resolve(fallback), Math.max(0, ms));
  });
  try {
    return await Promise.race([task.catch(() => fallback), timeout]);
  } finally {
    clearTimeout(timer);
  }
}

type EdgeRuntimeLike = { waitUntil(promise: Promise<unknown>): void };

/** 응답을 보낸 뒤에도 끝까지 실행한다(Supabase Edge Runtime). 없으면 그냥 흘려보낸다. */
export function runInBackground(label: string, task: Promise<unknown>) {
  const safe = task.catch((e) => console.error(`memory ${label} failed`, e instanceof Error ? e.message : String(e)));
  const runtime = (globalThis as { EdgeRuntime?: EdgeRuntimeLike }).EdgeRuntime;
  if (runtime?.waitUntil) runtime.waitUntil(safe);
}

export async function loadProfile(ctx: AgentContext): Promise<string> {
  const { data, error } = await ctx.supabase.from("user_profile").select("summary").maybeSingle();
  if (error) {
    console.error("memory profile load failed", error.code ?? error.message);
    return "";
  }
  return typeof data?.summary === "string" ? data.summary : "";
}

export type FindOptions = {
  kind?: MemoryKind;
  count?: number;
  minSimilarity?: number;
  since?: Date;
};

/** 이미 만든 임베딩으로 비슷한 기억을 찾는다. 실패하면 빈 배열. */
export async function matchMemories(ctx: AgentContext, embedding: number[], opts: FindOptions = {}): Promise<MemoryHit[]> {
  if (embedding.length !== EMBED_DIM) return [];
  const { data, error } = await ctx.supabase.rpc("match_memories", {
    query: toPgVector(embedding),
    match_count: opts.count ?? 3,
    min_similarity: opts.minSimilarity ?? RECALL_MIN_SIMILARITY,
    filter_kind: opts.kind ?? null,
    since: opts.since?.toISOString() ?? null,
  });
  if (error) {
    console.error("memory match failed", error.code ?? error.message);
    return [];
  }
  return (Array.isArray(data) ? data : []).filter((m) => typeof m?.description === "string" && m.description.trim());
}

/** 글을 임베딩해서 비슷한 기억을 찾는다. 실패하면 빈 배열. */
export async function findMemories(
  ctx: AgentContext,
  text: string,
  opts: FindOptions & { task?: EmbedTask; deadlineMs: number },
): Promise<MemoryHit[]> {
  const embedding = await embedText(text, { task: opts.task ?? "RETRIEVAL_QUERY", deadlineMs: opts.deadlineMs });
  if (!embedding) return [];
  return await matchMemories(ctx, embedding, opts);
}

async function insertMemory(ctx: AgentContext, row: Record<string, unknown>, embedding: number[], now: Date) {
  const { error } = await ctx.supabase.from("memories").insert({
    ...row,
    user_id: ctx.userId,
    season: seasonOf(now),
    time_of_day: timeOfDayOf(now),
    embedding: toPgVector(embedding),
  });
  if (error) throw new Error(`insert ${error.code ?? error.message}`);
}

/**
 * place_type을 영문 소문자 한 단어로 정리한다. 모델이 "home/office (desk ...)"처럼 문장을 주면 첫 단어만 쓰고,
 * 영문 단어가 없으면 null.
 */
export function normalizePlaceType(raw: string | undefined | null): string | null {
  const word = raw?.trim().toLowerCase().match(/^[a-z]+(?:_[a-z]+)*/)?.[0];
  return word ? word.slice(0, 30) : null;
}

/** 방문 저장. 30분 안에 비슷한 방문이 있으면 건너뛴다. [embedding]은 scene.summary의 임베딩. */
export async function saveVisit(ctx: AgentContext, scene: SceneInfo, embedding: number[], now = new Date()) {
  const summary = scene.summary.trim().slice(0, MEMORY_TEXT_MAX_LENGTH);
  if (!summary || embedding.length !== EMBED_DIM) return;
  const recent = await matchMemories(ctx, embedding, {
    kind: "visit",
    count: 1,
    minSimilarity: VISIT_DEDUPE_SIMILARITY,
    since: new Date(now.getTime() - VISIT_DEDUPE_MS),
  });
  if (recent.length > 0) {
    console.log("memory visit skipped (recent similar)");
    return;
  }
  await insertMemory(ctx, {
    kind: "visit",
    description: summary,
    place_type: normalizePlaceType(scene.placeType),
    mood: scene.mood?.trim().slice(0, 50) || null,
  }, embedding, now);
  console.log("memory visit saved");
}

/** 이야기 저장(대화에서 들은 경험·감정·취향). */
export async function saveStory(ctx: AgentContext, text: string, mood: string | undefined, deadlineMs: number) {
  const description = text.trim().slice(0, MEMORY_TEXT_MAX_LENGTH);
  if (!description) return;
  const embedding = await embedText(description, { task: "RETRIEVAL_DOCUMENT", deadlineMs });
  if (!embedding) throw new Error("embed failed");
  await insertMemory(ctx, { kind: "story", description, mood: mood?.trim().slice(0, 50) || null }, embedding, new Date());
  console.log("memory story saved");
}

/** 프로필 전체를 새 요약으로 바꾼다. */
export async function updateProfile(ctx: AgentContext, summary: string) {
  const text = summary.trim().slice(0, PROFILE_MAX_LENGTH);
  if (!text) return;
  const { error } = await ctx.supabase.from("user_profile").upsert({ user_id: ctx.userId, summary: text }, { onConflict: "user_id" });
  if (error) throw new Error(`profile ${error.code ?? error.message}`);
  console.log("memory profile updated");
}
