// 요청 본문 검사: 앱 ↔ 에이전트 약속(CLAUDE.md) 형식으로 맞춘다. index.ts에서 쓰고, 테스트할 수 있게 따로 둔다.

import { AgentError, type AgentRequest, type Detail, type HistoryItem, type SoundModeOrOff } from "./types.ts";

const MAX_IMAGE_BASE64_LENGTH = 2_000_000; // 약 1.5MB JPEG (describe-scene과 같음)
const MAX_INPUT_LENGTH = 1_000;
const MAX_HISTORY = 6;
const MAX_HISTORY_TEXT_LENGTH = 2_000;
const MAX_SOUND_ID_LENGTH = 100;
const SOUND_MODES = new Set<string>(["off", "ambient", "music"]);

/** 요청 본문을 검사해 약속 형식으로 맞춘다. 잘못되면 AgentError. */
export function parseRequest(body: any): AgentRequest {
  if (typeof body !== "object" || body === null) throw new AgentError(400, "invalid_json");

  const inputType = body.input_type;
  if (inputType !== "speech" && inputType !== "describe" && inputType !== "sound" && inputType !== "watch") {
    throw new AgentError(400, "invalid_input_type");
  }

  const input = typeof body.input === "string" ? body.input.trim() : "";
  // sound·watch는 사용자 말이 없는 요청이라 빈 input을 허용한다.
  if (!input && inputType !== "sound" && inputType !== "watch") throw new AgentError(400, "input_required");
  if (input.length > MAX_INPUT_LENGTH) throw new AgentError(400, "input_too_long");

  const image = parseImage(body.image);
  // watch만: 비교할 이전 사진. 다른 요청에서는 무시한다.
  const previousImage = inputType === "watch" ? parseImage(body.previous_image) : undefined;

  const history: HistoryItem[] = (Array.isArray(body.history) ? body.history : [])
    .filter((h: any) => (h?.role === "user" || h?.role === "agent") && typeof h?.text === "string" && h.text.trim())
    .slice(-MAX_HISTORY)
    .map((h: any) => ({ role: h.role, text: h.text.trim().slice(0, MAX_HISTORY_TEXT_LENGTH) }));

  // 모르는 값이나 빈 값이면 기본 모드(off)로 본다.
  const soundMode: SoundModeOrOff = SOUND_MODES.has(body.sound_mode) ? body.sound_mode : "off";
  // sound는 소리 모드(ambient/music) 안에서만 곡을 고른다.
  if (inputType === "sound" && soundMode === "off") throw new AgentError(400, "sound_mode_off");

  // 모르는 값이나 빈 값이면 자세한 묘사(full)로 본다.
  const detail: Detail = body.detail === "brief" ? "brief" : "full";

  // 지금 틀고 있는 곡. 문자열이 아니거나 너무 길면 없는 것으로 본다.
  const currentSoundId = typeof body.current_sound_id === "string" && body.current_sound_id.trim() &&
      body.current_sound_id.length <= MAX_SOUND_ID_LENGTH
    ? body.current_sound_id.trim()
    : undefined;

  return {
    input,
    input_type: inputType,
    image,
    history,
    sound_mode: soundMode,
    detail,
    ...(currentSoundId ? { current_sound_id: currentSoundId } : {}),
    ...(previousImage ? { previous_image: previousImage } : {}),
  };
}

/** base64 JPEG 필드. 없으면 undefined, 문자열이 아니면 400, 너무 크면 413. */
function parseImage(value: unknown): string | undefined {
  if (value == null) return undefined;
  if (typeof value !== "string") throw new AgentError(400, "invalid_image");
  if (value.length > MAX_IMAGE_BASE64_LENGTH) throw new AgentError(413, "image_too_large");
  return value || undefined;
}
