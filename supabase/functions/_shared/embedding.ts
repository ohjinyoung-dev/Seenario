// Gemini 임베딩 공용 코드: 글을 768차원 의미 좌표로 바꾼다(memories.embedding, match_memories).
// - 키는 gemini.ts와 같은 secret(GEMINI_API_KEY_<이름>)을 쓴다. 429·키 오류면 다음 키로 넘어간다.
// - 모델은 secret GEMINI_EMBED_MODEL로 바꿀 수 있다. 없으면 DEFAULT_EMBED_MODEL.
// - 실패하면 null을 돌려준다. 부르는 쪽은 기억 없이 진행한다(요청 자체를 실패시키지 않는다).
// - 로그에 글 내용은 남기지 않는다.

import { geminiKey, geminiKeyNames } from "./gemini.ts";

export const EMBED_DIM = 768;
const DEFAULT_EMBED_MODEL = "gemini-embedding-001";
const EMBED_MODEL = Deno.env.get("GEMINI_EMBED_MODEL")?.trim() || DEFAULT_EMBED_MODEL;
const MAX_TEXT_LENGTH = 2_000;
/** 키를 돌아가며 쓰기 위한 시작 위치(인스턴스 메모리). */
let nextKeyIndex = 0;

export type EmbedTask = "RETRIEVAL_DOCUMENT" | "RETRIEVAL_QUERY";

/** 길이가 EMBED_DIM보다 길면 앞부분만 쓰고, 길이 1로 맞춘다. 짧거나 숫자가 아니면 null. */
export function fitEmbedding(values: unknown): number[] | null {
  if (!Array.isArray(values) || values.length < EMBED_DIM) return null;
  const cut = values.slice(0, EMBED_DIM);
  if (!cut.every((v) => typeof v === "number" && Number.isFinite(v))) return null;
  const norm = Math.sqrt(cut.reduce((s: number, v: number) => s + v * v, 0));
  if (norm === 0) return null;
  return cut.map((v: number) => v / norm);
}

/** pgvector에 넘길 문자열 형식("[0.1,0.2,...]"). */
export function toPgVector(values: number[]): string {
  return `[${values.join(",")}]`;
}

export async function embedText(
  text: string,
  options: { task: EmbedTask; deadlineMs: number },
): Promise<number[] | null> {
  const input = text.trim().slice(0, MAX_TEXT_LENGTH);
  const keys = geminiKeyNames();
  if (!input || keys.length === 0 || options.deadlineMs <= 0) return null;

  const started = Date.now();
  const start = nextKeyIndex++ % keys.length;
  for (let i = 0; i < keys.length; i++) {
    const left = options.deadlineMs - (Date.now() - started);
    if (left <= 100) break;
    const keyName = keys[(start + i) % keys.length];
    try {
      const res = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${EMBED_MODEL}:embedContent`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json", "x-goog-api-key": geminiKey(keyName)! },
          body: JSON.stringify({
            model: `models/${EMBED_MODEL}`,
            content: { parts: [{ text: input }] },
            taskType: options.task,
            outputDimensionality: EMBED_DIM,
          }),
          signal: AbortSignal.timeout(left),
        },
      );
      if (res.ok) {
        const data = await res.json();
        const values = fitEmbedding(data?.embedding?.values);
        if (values) {
          console.log(`embed ok model=${EMBED_MODEL} key=${keyName} ms=${Date.now() - started}`);
          return values;
        }
        console.error(`embed bad shape model=${EMBED_MODEL} len=${data?.embedding?.values?.length ?? "none"}`);
        return null;
      }
      const errorText = await res.text();
      console.error(`embed error model=${EMBED_MODEL} key=${keyName} status=${res.status}`, errorText.slice(0, 200));
      // 키 탓(한도·키 오류)이면 다음 키로, 그 밖에는 포기한다.
      if (![401, 402, 403, 429].includes(res.status) && !(res.status === 400 && /api key/i.test(errorText))) return null;
    } catch (e) {
      console.error(`embed failed model=${EMBED_MODEL} key=${keyName}`, e instanceof Error ? e.name : String(e));
      return null;
    }
  }
  return null;
}
