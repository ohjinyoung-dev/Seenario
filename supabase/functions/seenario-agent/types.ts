// 앱 ↔ 에이전트 약속(CLAUDE.md)의 요청/응답 형식.

import type { SupabaseClient } from "jsr:@supabase/supabase-js@2";

export type InputType = "speech" | "describe" | "sound" | "watch";
export type SoundModeOrOff = "off" | "ambient" | "music";
/** 묘사 길이. brief(기본 모드)면 1~2문장, full이면 3~4문장. describe에만 쓴다. */
export type Detail = "brief" | "full";
export type HistoryItem = { role: "user" | "agent"; text: string };

export type AgentRequest = {
  input: string;
  input_type: InputType;
  /** base64 JPEG. 앱이 아직 보내지 않을 수 있다. */
  image?: string;
  history: HistoryItem[];
  sound_mode: SoundModeOrOff;
  /** 없거나 모르는 값이면 full. */
  detail: Detail;
  /** 앱이 지금 틀고 있는 곡의 sound_id(선택). describe에서 새 장면에도 어울리면 그 곡을 유지한다. */
  current_sound_id?: string;
  /** watch만. 비교할 이전 사진(base64 JPEG). 첫 요청(기준 장면)에는 없다. */
  previous_image?: string;
};

export type AgentAction = {
  type: "play_sound" | "stop_sound";
  sound_id?: string;
  title?: string;
  url?: string;
  volume?: number;
  loopable?: boolean;
};

export type AgentResponse = {
  speech: string;
  display: string;
  actions: AgentAction[];
  /** speech가 사용자에게 묻는 말로 끝나면 true(앱이 TTS 뒤 한 번 더 들을 수 있게). 선택 필드라 예전 앱은 무시한다. */
  expects_reply?: boolean;
  /** describe만. 기억을 잇는 질문을 붙이기 전의 묘사(엽서에 쓴다). 질문이 없으면 speech와 같다. */
  description?: string;
  /** describe만. 이 사진을 엽서로 공유해도 되면 true. 판단을 못 받았으면 photo_issue와 함께 뺀다. */
  photo_ok?: boolean;
  /** describe만. photo_ok가 false일 때만 보내는 이유 코드. */
  photo_issue?: PhotoIssue;
};

/** 공유하면 안 되는 사진의 이유. 여러 개면 이 순서에서 앞의 것 하나만 쓴다. */
export const PHOTO_ISSUES = ["face", "personal_info", "private_place", "blurry"] as const;
export type PhotoIssue = typeof PHOTO_ISSUES[number];
const PHOTO_ISSUE_SET = new Set<string>(PHOTO_ISSUES);

/**
 * Gemini가 돌려준 photo_ok/photo_issue를 응답 필드로 바꾼다.
 * - true면 { photo_ok: true }
 * - false이고 이유 코드가 목록에 있으면 { photo_ok: false, photo_issue }
 * - 그 밖(필드 없음, 타입이 다름, false인데 이유가 없거나 모르는 값)은 판단 못 함으로 보고 빈 객체(두 필드 모두 뺌)
 */
export function photoCheckFields(photoOk: unknown, photoIssue: unknown): Pick<AgentResponse, "photo_ok" | "photo_issue"> {
  if (photoOk === true) return { photo_ok: true };
  if (photoOk !== false) return {};
  const issue = typeof photoIssue === "string" ? photoIssue.trim().toLowerCase() : "";
  return PHOTO_ISSUE_SET.has(issue) ? { photo_ok: false, photo_issue: issue as PhotoIssue } : {};
}

/** 요청 하나를 처리하는 데 필요한 것. */
export type AgentContext = {
  /** 사용자 토큰이 실린 클라이언트(RLS가 이 사용자 기준). */
  supabase: SupabaseClient;
  /** 호출한 사용자 id(auth.users). 기억을 저장할 때 쓴다. */
  userId: string;
  request: AgentRequest;
  /** 이 시각(Date.now() 기준)까지 응답해야 한다. */
  deadlineAt: number;
};

/** 앱에 그대로 돌려줄 오류(상태 코드 + 짧은 코드). */
export class AgentError extends Error {
  constructor(readonly status: number, readonly code: string) {
    super(code);
  }
}

/** 지금 주변에서 들리는 소리 종류. sounds.contains와 같은 목록. */
export const EXISTING_SOUNDS = ["birds", "wind", "rain", "water", "traffic", "people", "music", "insects", "fire"] as const;
const EXISTING_SET = new Set<string>(EXISTING_SOUNDS);

/** 목록에 있는 소리 종류만 남기고 중복을 없앤다. */
export function normalizeExistingSounds(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  const out = new Set<string>();
  for (const v of value) {
    if (typeof v === "string" && EXISTING_SET.has(v.trim().toLowerCase())) out.add(v.trim().toLowerCase());
  }
  return [...out];
}

export function remainingMs(ctx: AgentContext): number {
  return ctx.deadlineAt - Date.now();
}
