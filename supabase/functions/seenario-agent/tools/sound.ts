// 소리 고르기 도구: 장면 태그로 sounds 테이블에서 음원 하나를 고른다.
// - 같은 mode이고 is_active인 음원만 후보로 본다.
// - existing_sounds(Gemini가 사진만 보고 짐작한, 주변에서 날 것 같은 소리)로는 빼지 않는다.
//   예전에는 contains와 겹치면 뺐지만, 사진으로 한 짐작이라 자주 틀렸다
//   (새 사진만 보고 새소리 곡이 빠짐, 카페 스피커 쪽을 보면 음악이 날 것 같다고 해서 배경음이 모두 빠짐).
//   실제 주변 소리와 겹쳐도 장면에 어울리는 소리를 트는 쪽을 택했다. 입력 형식은 그대로 둔다.
// - 장소가 반대인 음원은 뺀다. 장면 태그에 indoor가 있으면 tags에 outdoor가 있는 음원을,
//   outdoor가 있으면 indoor가 있는 음원을 후보에서 제외한다. 둘 다 있으면 장소로는 빼지 않는다.
// - 점수 = 겹친 태그 수 ÷ √(그 음원의 태그 수). 태그를 많이 단 음원이 늘 이기지 않으면서도,
//   태그가 적은 음원이 한두 개만 겹쳐서 쉽게 이기지 않도록 완만하게 나눈다.
//   가장 높은 점수끼리 동점이면 무작위로 고른다.
// - 겹친 태그가 없거나 점수가 MIN_SCORE보다 낮으면 고르지 않는다(null).
// - current_sound_id(앱이 지금 틀고 있는 곡)가 위 규칙을 통과한 후보에 있고 점수가 최고점의 KEEP_RATIO 이상이면
//   그 곡을 그대로 고른다. 같은 방에서 묘사를 다시 해도 곡이 바뀌지 않게 하고, 장소가 확 바뀌면 바뀌게 한다.

import type { SupabaseClient } from "jsr:@supabase/supabase-js@2";
import { normalizeTags, type SoundTag } from "../../_shared/sound_tags.ts";

/** 이 점수보다 낮으면 고르지 않는다. 0이면 태그가 하나라도 겹치면 된다. */
export const MIN_SCORE = 0;

/** 지금 곡의 점수가 최고점의 이 비율 이상이면 지금 곡을 유지한다. */
export const KEEP_RATIO = 0.7;

const SOUND_BUCKET = "sounds";
const SOUND_URL_EXPIRES_SEC = 60 * 60; // 재생 URL 유효 시간(1시간)

export type SoundPickInput = {
  mode: "off" | "ambient" | "music";
  /** 어울리는 상황 태그(SOUND_TAGS 값). */
  tags: readonly string[];
  /**
   * Gemini가 사진으로 짐작한, 주변에서 날 것 같은 소리 종류(sounds.contains와 같은 목록).
   * 곡 고르기에는 쓰지 않는다(위 설명). 로그와 나중을 위해 입력에는 남겨 둔다.
   */
  existing_sounds: readonly string[];
  /** 앱이 지금 틀고 있는 곡의 sound_id(선택). 새 장면에도 어울리면 이 곡을 그대로 고른다. */
  current_sound_id?: string;
};

export type SoundPick = { sound_id: string; title: string; url: string; loopable: boolean };

/** sounds 테이블에서 읽어 오는 행. */
export type SoundCandidate = {
  id: string;
  title: string;
  file_path: string;
  loopable: boolean;
  tags: string[];
  contains: string[];
};

/** 음원 하나의 점수(겹친 태그 수 ÷ √음원의 태그 수)와 겹친 태그 수. */
function score(row: SoundCandidate, wanted: Set<string>): { overlap: number; score: number } {
  const tags = row.tags ?? [];
  const overlap = tags.filter((t) => wanted.has(t)).length;
  return { overlap, score: tags.length === 0 ? 0 : overlap / Math.sqrt(tags.length) };
}

/**
 * 장면이 indoor면 outdoor 음원을, outdoor면 indoor 음원을 뺄 태그 목록.
 * 둘 다 있으면(테라스처럼 애매한 장면) 장소로는 빼지 않고 점수만으로 고른다.
 */
function oppositePlaceTags(wanted: Set<string>): string[] {
  const indoor = wanted.has("indoor");
  const outdoor = wanted.has("outdoor");
  if (indoor && !outdoor) return ["outdoor"];
  if (outdoor && !indoor) return ["indoor"];
  return [];
}

/**
 * DB 없이 후보 중에서 고른다(pickSound가 쓰고, 테스트도 이걸 직접 부른다).
 * [rows]는 이미 같은 mode, is_active인 음원이라고 본다. [random]은 0 이상 1 미만을 돌려준다.
 */
export function chooseSound(
  rows: readonly SoundCandidate[],
  input: SoundPickInput,
  random: () => number = Math.random,
): SoundCandidate | null {
  if (input.mode === "off") return null;
  const wanted = new Set<string>(normalizeTags(input.tags));
  if (wanted.size === 0) return null;
  const opposite = oppositePlaceTags(wanted);

  const scored = rows
    .filter((r) => !(r.tags ?? []).some((t) => opposite.includes(t)))
    .map((r) => ({ r, ...score(r, wanted) }))
    .filter((s) => s.overlap > 0 && s.score >= MIN_SCORE);
  if (scored.length === 0) return null;

  const best = Math.max(...scored.map((s) => s.score));
  const current = input.current_sound_id ? scored.find((s) => s.r.id === input.current_sound_id) : undefined;
  if (current && current.score >= best * KEEP_RATIO) return current.r;
  const top = scored.filter((s) => s.score === best);
  return top[Math.floor(random() * top.length)].r;
}

/** 음원을 골라 1시간짜리 signed URL과 함께 돌려준다. 고르지 못하면 null. */
export async function pickSound(supabase: SupabaseClient, input: SoundPickInput): Promise<SoundPick | null> {
  if (input.mode === "off") return null;
  const tags: SoundTag[] = normalizeTags(input.tags);
  if (tags.length === 0) return null;

  const { data, error } = await supabase
    .from("sounds")
    .select("id, title, file_path, loopable, tags, contains")
    .eq("mode", input.mode)
    .eq("is_active", true)
    .overlaps("tags", tags);
  if (error) {
    console.error("sounds read failed", error.message);
    return null;
  }

  const chosen = chooseSound((data ?? []) as SoundCandidate[], { ...input, tags });
  if (!chosen) return null;

  const { data: signed, error: urlError } = await supabase.storage
    .from(SOUND_BUCKET)
    .createSignedUrl(chosen.file_path, SOUND_URL_EXPIRES_SEC);
  if (urlError || !signed?.signedUrl) {
    console.error("sound signed url failed", chosen.file_path, urlError?.message);
    return null;
  }
  return { sound_id: chosen.id, title: chosen.title, url: signed.signedUrl, loopable: chosen.loopable };
}
