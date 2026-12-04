// 실행: deno test --allow-env supabase/functions/seenario-agent/photo_check_test.ts
import { assertEquals } from "jsr:@std/assert@1";
import { photoCheckFields } from "./types.ts";

Deno.test("photoCheckFields: 공유해도 되면 photo_ok만", () => {
  assertEquals(photoCheckFields(true, undefined), { photo_ok: true });
  // true인데 이유가 같이 와도 이유는 보내지 않는다.
  assertEquals(photoCheckFields(true, "face"), { photo_ok: true });
});

Deno.test("photoCheckFields: false면 이유 코드와 함께", () => {
  assertEquals(photoCheckFields(false, "face"), { photo_ok: false, photo_issue: "face" });
  assertEquals(photoCheckFields(false, "personal_info"), { photo_ok: false, photo_issue: "personal_info" });
  assertEquals(photoCheckFields(false, "private_place"), { photo_ok: false, photo_issue: "private_place" });
  assertEquals(photoCheckFields(false, " Blurry "), { photo_ok: false, photo_issue: "blurry" });
});

Deno.test("photoCheckFields: 판단을 못 받았으면 두 필드 모두 뺀다", () => {
  // 필드 없음(JSON 파싱 실패 포함)
  assertEquals(photoCheckFields(undefined, undefined), {});
  // 타입이 다름
  assertEquals(photoCheckFields("true", undefined), {});
  assertEquals(photoCheckFields(1, "face"), {});
  // false인데 이유가 없거나 모르는 값
  assertEquals(photoCheckFields(false, undefined), {});
  assertEquals(photoCheckFields(false, ""), {});
  assertEquals(photoCheckFields(false, "nsfw"), {});
});
