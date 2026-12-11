// describe: 반복 없이 고정 순서로 처리한다. 사진 → Gemini 1번 → 묘사(+소리 모드면 태그로 곡 고르기 → play_sound).
// detail이 brief(기본 모드)면 묘사를 1~2문장으로 짧게 한다. full은 3~4문장(120~150자).
// 묘사+질문(또는 다시 찍기 안내)은 앱 화면 글 상자에 한 번에 보이도록 190자를 넘기지 않는다(prompts.ts describeSpeech).
// 같은 호출에서 이 사진을 엽서로 공유해도 되는지(photo_ok, photo_issue)도 판단한다. 모든 모드에서 한다.
// 개인화 메모리:
// - 묘사와 같은 호출에서 장면 요약(scene_summary)을 받아, 방문 기억(visit)으로 백그라운드 저장한다(30분 안 비슷한 방문은 건너뜀).
// - full이고 바로 앞에서 묻지 않았고 시간이 넉넉하면, 장면 요약과 비슷한 지난 기억을 찾아 "기억을 잇는 질문" 1문장을 묘사 뒤에 붙인다.
//   질문 단계가 실패하거나 시간이 모자라면 묘사만 보낸다.

import { embedText } from "../_shared/embedding.ts";
import { callGemini, extractText, parseJsonText } from "../_shared/gemini.ts";
import type { SoundMode } from "../_shared/sound_pick.ts";
import { SOUND_TAG_KEYS } from "../_shared/sound_tags.ts";
import {
  endsWithQuestion,
  formatMemoriesForPrompt,
  loadProfile,
  matchMemories,
  type MemoryHit,
  runInBackground,
  saveVisit,
  type SceneInfo,
  shouldAskQuestion,
  VISIT_DEDUPE_MS,
  withTimeout,
} from "./memory.ts";
import {
  briefDescribeInstruction,
  describeInstruction,
  describeSpeech,
  fitDescription,
  memoryQuestionPrompt,
  systemPrompt,
} from "./prompts.ts";
import { logPick, playAction } from "./sound_tools.ts";
import {
  type AgentAction,
  type AgentContext,
  AgentError,
  type AgentResponse,
  EXISTING_SOUNDS,
  PHOTO_ISSUES,
  photoCheckFields,
  remainingMs,
} from "./types.ts";

/** 질문 단계를 시작하려면 남아 있어야 하는 시간. */
const QUESTION_MIN_MS = 4_000;
/** 장면 요약 임베딩·프로필 읽기에 쓰는 최대 시간. */
const MEMORY_LOOKUP_MS = 1_500;
/** 백그라운드 방문 저장에서 임베딩을 기다리는 시간(응답과 상관없이 돈다). */
const BACKGROUND_EMBED_MS = 8_000;
const MAX_QUESTION_LENGTH = 200;

const SCENE_PROPERTIES = {
  scene_summary: { type: "STRING" },
  place_type: { type: "STRING" },
  mood: { type: "STRING" },
  // 엽서 공유용 사진 검사. photo_issue는 photo_ok가 false일 때만.
  photo_ok: { type: "BOOLEAN" },
  photo_issue: { type: "STRING", enum: [...PHOTO_ISSUES] },
};

const SPEECH_ONLY_SCHEMA = {
  type: "OBJECT",
  properties: { speech: { type: "STRING" }, ...SCENE_PROPERTIES },
  required: ["speech", "scene_summary", "photo_ok"],
};

const WITH_SOUND_SCHEMA = {
  type: "OBJECT",
  properties: {
    speech: { type: "STRING" },
    tags: { type: "ARRAY", items: { type: "STRING", enum: SOUND_TAG_KEYS } },
    existing_sounds: { type: "ARRAY", items: { type: "STRING", enum: [...EXISTING_SOUNDS] } },
    ...SCENE_PROPERTIES,
  },
  required: ["speech", "tags", "existing_sounds", "scene_summary", "photo_ok"],
};

const QUESTION_SCHEMA = {
  type: "OBJECT",
  properties: { question: { type: "STRING" } },
  required: ["question"],
};

const str = (v: unknown) => (typeof v === "string" ? v.trim() : "");

export async function describe(ctx: AgentContext): Promise<AgentResponse> {
  const { request } = ctx;
  // 사진이 없으면 앱이 기존 describe-scene으로 대신 묘사한다.
  if (!request.image) throw new AgentError(400, "image_required");
  const soundOn = request.sound_mode !== "off";

  const body = {
    systemInstruction: { parts: [{ text: systemPrompt(request.sound_mode, true, true) }] },
    contents: [{
      role: "user",
      parts: [
        { text: request.detail === "brief" ? briefDescribeInstruction(soundOn) : describeInstruction(soundOn) },
        { inline_data: { mime_type: "image/jpeg", data: request.image } },
      ],
    }],
    // 풍경 묘사는 깊은 추론이 필요 없으므로 생각 단계를 최소로 줄여 응답 속도를 높인다.
    generationConfig: {
      thinkingConfig: { thinkingLevel: "minimal" },
      responseMimeType: "application/json",
      responseSchema: soundOn ? WITH_SOUND_SCHEMA : SPEECH_ONLY_SCHEMA,
    },
  };

  const result = await callGemini(body, { deadlineMs: remainingMs(ctx) });
  if (!result.data) throw new AgentError(502, "gemini_failed");

  const text = extractText(result.data);
  const parsed = parseJsonText(text);
  // JSON이 아니면 글자 그대로를 묘사로 쓴다.
  const rawDescription = (typeof parsed?.speech === "string" ? parsed.speech : parsed ? "" : text).trim();
  if (!rawDescription) {
    console.error("describe empty response", result.model, text.slice(0, 200));
    throw new AgentError(502, "empty_response");
  }
  // JSON을 못 받았으면(parsed 없음) 판단도 못 받은 것이므로 두 필드를 모두 뺀다.
  const photo = photoCheckFields(parsed?.photo_ok, parsed?.photo_issue);
  const photoLog = photo.photo_ok === undefined ? "unknown" : photo.photo_ok ? "ok" : photo.photo_issue;
  console.log(`describe ok model=${result.model} detail=${request.detail} photo=${photoLog}`);

  const scene: SceneInfo = {
    summary: str(parsed?.scene_summary) || rawDescription,
    placeType: str(parsed?.place_type) || undefined,
    mood: str(parsed?.mood) || undefined,
  };

  // 곡 고르기와 기억 단계는 서로 기다릴 필요가 없어서 함께 돌린다.
  const soundTask = soundOn
    ? logPick(
      ctx,
      request.sound_mode as SoundMode,
      parsed?.tags,
      parsed?.existing_sounds,
      "describe",
      request.current_sound_id,
    )
    : Promise.resolve(null);
  // 흐리거나 어두워 알아볼 수 없는 사진은 쓸모없는 기억이 되므로 방문으로 저장하지 않고,
  // 기억을 잇는 질문 대신 다시 찍기 안내를 붙인다(describeSpeech).
  const blurry = photo.photo_issue === "blurry";
  // 화면 글 상자에 한 번에 보이도록 자른다(흐리면 안내 자리를 남김). 엽서 글도 같은 글을 쓴다.
  const description = fitDescription(rawDescription, blurry);
  if (description.length < rawDescription.length) {
    console.log(`describe clipped ${rawDescription.length}->${description.length}`);
  }
  if (blurry) console.log("memory visit skipped, retake note added (blurry photo)");
  const questionTask = rememberAndAsk(ctx, description, scene, !blurry);
  const [pick, question] = await Promise.all([soundTask, questionTask]);

  const actions: AgentAction[] = [];
  if (pick?.sound) actions.push(playAction(pick.sound));
  const speech = describeSpeech(description, question, blurry);
  // description은 질문을 붙이기 전의 묘사. 엽서에는 질문 없이 이것만 쓴다.
  return { speech, display: speech, actions, expects_reply: endsWithQuestion(speech), description, ...photo };
}

/** 방문을 기억하고, 조건이 맞으면 기억을 잇는 질문을 만든다. 질문을 만들지 않으면 빈 문자열. 절대 throw하지 않는다. */
async function rememberAndAsk(
  ctx: AgentContext,
  description: string,
  scene: SceneInfo,
  saveVisitOk: boolean,
): Promise<string> {
  const { request } = ctx;
  // 흐린 사진(saveVisitOk false)이면 질문도 만들지 않는다(다시 찍기 안내를 붙임).
  const wantQuestion = saveVisitOk && request.detail === "full" && shouldAskQuestion(request.history) &&
    remainingMs(ctx) >= QUESTION_MIN_MS;

  if (!wantQuestion) {
    if (saveVisitOk) runInBackground("visit", embedAndSaveVisit(ctx, scene));
    return "";
  }

  try {
    const [embedding, profile] = await Promise.all([
      embedText(scene.summary, { task: "RETRIEVAL_DOCUMENT", deadlineMs: MEMORY_LOOKUP_MS }),
      withTimeout(loadProfile(ctx), MEMORY_LOOKUP_MS, ""),
    ]);

    let hits: MemoryHit[] = [];
    if (embedding) {
      // 방금(30분 안) 저장한 같은 곳의 방문은 "지난 기억"이 아니므로 뺀다. 찾은 뒤에 이번 방문을 저장한다.
      const recentCutoff = Date.now() - VISIT_DEDUPE_MS;
      hits = (await withTimeout(matchMemories(ctx, embedding, { count: 6 }), MEMORY_LOOKUP_MS, []))
        .filter((m) => m.kind === "story" || new Date(m.created_at).getTime() < recentCutoff)
        .slice(0, 3);
      if (saveVisitOk) runInBackground("visit", saveVisit(ctx, scene, embedding));
    } else if (saveVisitOk) {
      runInBackground("visit", embedAndSaveVisit(ctx, scene));
    }
    console.log(`describe memory hits=${hits.length} profile=${profile ? "yes" : "no"}`);

    const left = remainingMs(ctx) - 500;
    if (left < 1_500) return "";
    return await makeQuestion(description, formatMemoriesForPrompt(profile, hits, new Date()), left);
  } catch (e) {
    console.error("describe memory step failed", e instanceof Error ? e.message : String(e));
    return "";
  }
}

async function embedAndSaveVisit(ctx: AgentContext, scene: SceneInfo) {
  const embedding = await embedText(scene.summary, { task: "RETRIEVAL_DOCUMENT", deadlineMs: BACKGROUND_EMBED_MS });
  if (embedding) await saveVisit(ctx, scene, embedding);
}

/** 묘사 뒤에 붙일 질문 1문장. 물음표로 끝나지 않거나 너무 길면 버린다. */
async function makeQuestion(description: string, memoryBlock: string, deadlineMs: number): Promise<string> {
  const body = {
    contents: [{ role: "user", parts: [{ text: memoryQuestionPrompt(description, memoryBlock) }] }],
    generationConfig: {
      thinkingConfig: { thinkingLevel: "minimal" },
      responseMimeType: "application/json",
      responseSchema: QUESTION_SCHEMA,
    },
  };
  const result = await callGemini(body, { deadlineMs });
  if (!result.data) return "";
  const question = str(parseJsonText(extractText(result.data))?.question);
  if (!question || question.length > MAX_QUESTION_LENGTH || !endsWithQuestion(question)) return "";
  console.log(`describe question ok model=${result.model} memory=${memoryBlock ? "yes" : "no"}`);
  return question;
}
