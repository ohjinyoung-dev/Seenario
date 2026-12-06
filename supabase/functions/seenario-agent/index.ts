// 씨나리오 에이전트. 앱 ↔ 에이전트 약속(CLAUDE.md) 형식으로 요청을 받아 { speech, display, actions }를 돌려준다.
// - AI는 Gemini만 쓴다. API 키는 Edge Function secret(GEMINI_API_KEY_<이름>, _shared/gemini.ts 참고)에만 둔다.
// - describe("묘사해줘"): 반복 없이 사진 → Gemini 1번 → 묘사. 사진이 없으면 400(앱이 describe-scene으로 대신 묘사).
//   detail이 brief(기본 모드)면 1~2문장으로 무엇이 있는지만 짧게 말한다.
// - speech(그 밖의 말): 생각 → 도구 사용 → 판단을 최대 3번 반복한 뒤 답한다.
// - sound(소리 모드를 켤 때): 묘사 없이 사진 → Gemini 1번 → 곡 고르기. speech/display는 빈 문자열.
// - watch(지켜보기): 앱이 휴대폰 안에서 장면이 바뀐 것 같을 때 아까 사진 + 지금 사진을 보낸다.
//   Gemini 1번으로 의미 있는 변화인지 보고 한 문장으로 알린다. 아니면 speech는 빈 문자열(watch.ts).
// - 곡 고르기는 tools/sound.ts를 쓰고, 고른 곡은 actions의 play_sound로 보낸다.
// - 개인화 메모리(memory.ts): describe는 방문을 글로 기억하고 비슷한 지난 기억으로 질문 1문장을 붙인다.
//   speech는 기억을 프롬프트에 넣고 remember/update_profile 도구를 쓴다. 응답의 expects_reply는 질문으로 끝나는지.
// - 사진은 요청 처리에만 쓰고 저장하지 않는다. 로그에도 사진과 사용자 말 전문은 남기지 않는다.
// - 로그인한(익명 포함) 사용자만 호출할 수 있다.

import { HAS_GEMINI_KEY } from "../_shared/gemini.ts";
import { json, signedInUserId, userClient } from "../_shared/http.ts";
import { describe } from "./describe.ts";
import { parseRequest } from "./request.ts";
import { soundOnly } from "./sound_request.ts";
import { converse } from "./speech.ts";
import { type AgentContext, AgentError } from "./types.ts";
import { watch } from "./watch.ts";

/** 서버 전체 응답 시간. 앱의 20초 안에 describe-scene 대신 묘사 시간이 남도록 짧게 둔다. */
const TOTAL_DEADLINE_MS = 15_000;
Deno.serve(async (req) => {
  const started = Date.now();
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!HAS_GEMINI_KEY) return json({ error: "server_not_configured" }, 500);

  const client = userClient(req);
  if (!client) return json({ error: "unauthorized" }, 401);

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }

  try {
    const request = parseRequest(body);
    const userId = await signedInUserId(client.supabase, client.token);
    if (!userId) return json({ error: "unauthorized" }, 401);

    console.log(
      `agent request input_type=${request.input_type} sound_mode=${request.sound_mode} detail=${request.detail} ` +
        `image=${request.image ? "yes" : "no"}${request.previous_image ? "+previous" : ""} history=${request.history.length}`,
    );
    const ctx: AgentContext = { supabase: client.supabase, userId, request, deadlineAt: started + TOTAL_DEADLINE_MS };
    const response = request.input_type === "describe"
      ? await describe(ctx)
      : request.input_type === "sound"
      ? await soundOnly(ctx)
      : request.input_type === "watch"
      ? await watch(ctx)
      : await converse(ctx);
    console.log(`agent ok in ${Date.now() - started}ms actions=${JSON.stringify(response.actions.map((a) => a.type))}`);
    return json(response);
  } catch (e) {
    if (e instanceof AgentError) {
      console.error(`agent error ${e.status} ${e.code} in ${Date.now() - started}ms`);
      return json({ error: e.code }, e.status);
    }
    console.error("agent unexpected error", e);
    return json({ error: "internal_error" }, 500);
  }
});
