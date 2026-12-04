// 에이전트의 기억 도구(remember, update_profile). speech에서 소리 모드와 상관없이 항상 준다.
// - 저장은 응답을 늦추지 않도록 백그라운드로 한다(runInBackground). 모델에는 바로 saved를 돌려준다.

import {
  MEMORY_TEXT_MAX_LENGTH,
  PROFILE_MAX_LENGTH,
  runInBackground,
  saveStory,
  updateProfile,
} from "./memory.ts";
import type { AgentContext } from "./types.ts";

/** 백그라운드 저장 하나에 주는 임베딩 대기 시간. 응답과 상관없이 돈다. */
const BACKGROUND_EMBED_MS = 8_000;

export const MEMORY_TOOL_NAMES = new Set(["remember", "update_profile"]);

export const MEMORY_TOOL_DECLARATIONS = [
  {
    name: "remember",
    description: "사용자가 들려준 개인적인 경험, 감정, 취향을 기억해 둔다. 나중에 비슷한 장소나 상황에서 다시 꺼내 대화에 쓴다.",
    parameters: {
      type: "OBJECT",
      properties: {
        text: {
          type: "STRING",
          description: `기억할 내용 한두 문장(${MEMORY_TEXT_MAX_LENGTH}자 이내). 사용자 말에 가깝게, '사용자는 ~' 형태로.`,
        },
        mood: { type: "STRING", description: "그때의 감정이나 분위기 한 단어(예: 그리움, 설렘, 편안함). 모르면 비워 둬." },
      },
      required: ["text"],
    },
  },
  {
    name: "update_profile",
    description: "사용자에 대한 메모(오래 남는 성향·취향·관계)를 새로 고쳐 쓴다. 지금 메모에 새로 알게 된 것을 더한 전체를 보낸다.",
    parameters: {
      type: "OBJECT",
      properties: {
        summary: { type: "STRING", description: `고쳐 쓴 메모 전체(${PROFILE_MAX_LENGTH}자 이내).` },
      },
      required: ["summary"],
    },
  },
];

/** 기억 도구를 실행하고 모델에게 돌려줄 결과를 만든다. */
export function runMemoryTool(ctx: AgentContext, name: string, args: Record<string, unknown>): Record<string, unknown> {
  switch (name) {
    case "remember": {
      const text = typeof args.text === "string" ? args.text.trim() : "";
      if (!text) return { saved: false, note: "기억할 내용이 비어 있음" };
      const mood = typeof args.mood === "string" ? args.mood : undefined;
      runInBackground("story", saveStory(ctx, text, mood, BACKGROUND_EMBED_MS));
      return { saved: true };
    }
    case "update_profile": {
      const summary = typeof args.summary === "string" ? args.summary.trim() : "";
      if (!summary) return { saved: false, note: "메모가 비어 있음" };
      runInBackground("profile", updateProfile(ctx, summary));
      return { saved: true };
    }
    default:
      return { error: "unknown_tool" };
  }
}
