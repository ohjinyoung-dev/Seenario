# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 프로젝트 개요

- **앱 이름**: 씨나리오(Seenario, See + Scenario)
- **팀**: 버저비터(2인). AI 경진대회 출품작.
- **목적**: 시각장애인이 머무는 공간의 분위기를 감성적으로 느낄 수 있도록, 카메라에 비친 풍경을 라디오처럼 묘사해 주는 앱.
- **사용 흐름**: 빅스비로 앱 실행 → 카메라 상시 켜짐 → "지금 풍경 묘사해줘" 음성 명령(또는 화면 탭) → 사진 1장 캡처 → AI 묘사 → TTS 낭독.
- **사운드 모드**: 기본값은 `off`(실제 환경 소리와 겹치지 않도록). 사용자가 음성으로 `ambient` / `music` 모드를 선택한다. `user_settings.sound_mode`에 저장.
- **묘사 저장**: 좋았던 묘사와 상황 태그를 `memories` 테이블에 저장해 나중에 다시 듣는다.
- **백엔드**: Supabase(익명 로그인, PostgreSQL, RLS). AI 호출(Gemini 장면 분석, Claude 문장 생성)은 **Supabase Edge Function에서만** 하고, AI API 키는 절대 앱에 넣지 않는다. 앱에는 Supabase URL/anon key만 둔다.

### 전체 사용 흐름 (현재 구현)

1. 앱 실행 → 빠진 권한이 있으면 TTS로 "곧 카메라와 마이크 권한을 묻는 창이 떠요. '앱 사용 중에만 허용'을 선택해 주세요." 안내 후 카메라·마이크 권한을 한 번에 요청한다.
2. 권한이 있으면 카메라 미리보기가 화면 전체에 켜지고, 시작 안내를 TTS로 읽는다.
   - 화면은 세로로 고정한다(`AndroidManifest.xml` `screenOrientation="portrait"`, 회전해도 Activity가 다시 만들어지지 않게). 사진은 폰을 든 방향대로 바로 세운다(`camera/CameraOrientation`: 폰 기울기 → ImageAnalysis `targetRotation`, 에이전트 요청·엽서 사진 모두).
   - 시작 안내는 읽는 순간 TalkBack(`isTouchExplorationEnabled`) 여부로 고른다(`voice/UsageGuide`). 꺼짐: "씨나리오가 준비됐어요. 화면을 누르고 알림이 오면 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. 처음이시면 '사용법'이라고 말해 보세요." 켜짐: "준비됐어요." 뒤에 "먼저 화면 가운데를 한 번 탭해 주세요."(두 번 탭은 포커스 항목을 누르므로)를 넣고 "누르고" 대신 "그다음 두 번 탭하고". "알림이 오면"은 처음 사용자 시작 안내에만 넣는다(사용법·힌트 글에는 없음).
   - 익숙한 사용자에게는 "씨나리오가 준비됐어요."만 읽는다(지난 모드·절전 안내는 그대로 붙음). 기준은 TalkBack 켜짐/꺼짐별 "성공한 실행" 3번(`voice/GuideFamiliarity`, DataStore `usage_guide`). 한 번 켠 동안(프로세스) 처음 성공했을 때만 그때 TalkBack 상태로 1번 센다. 성공은 말을 알아들음(명령·질문 모두)과 길게 눌러 묘사이고, 화면 밀기는 세지 않는다. 켤 때 읽은 횟수로 그 실행 동안 판단한다(3번째를 채운 다음 실행부터 짧아짐). 음성 인식을 못 쓰는 기기의 시작 안내("화면을 누르면 주변을 묘사해 드려요.")는 그대로다.
   - 결과가 없을 때 화면 아래 힌트 글: "화면을 누르고 '묘사해줘'라고 하거나, 주변에 대해 궁금한 걸 말해 보세요. 길게 누르면 바로 묘사해요. 처음이시면 '사용법'이라고 말해 보세요."(TalkBack은 두 번 탭 문구). 익숙한 사용자에게는 "처음이시면" 문장만 뺀다.
3. 화면 탭 / 이어폰 버튼 → 한 번 듣기(눌러서 말하기). 상태: "듣는 중". 볼륨 키는 볼륨 조절용으로 남겨 둔다.
   - 이어폰 버튼은 `HEADSETHOOK`·`MEDIA_PLAY_PAUSE`·`MEDIA_PLAY`·`MEDIA_PAUSE`를 받는다(버즈 같은 블루투스 이어폰은 일시정지 상태에서 `MEDIA_PLAY`를 보냄). Android는 이어폰 버튼을 "최근에 직접 미디어 소리를 낸 앱"에게만 보내는데 TTS는 앱이 직접 재생하는 게 아니라서(알림음은 탭한 뒤에야 울림), 앱이 화면에 올라올 때마다 0.3초 무음을 직접 재생해 버튼을 받는다(`voice/MediaButtonClaim`). 다른 앱이 뒤에서 재생을 시작하면 버튼이 그쪽으로 넘어가고, 씨나리오 화면에 다시 들어오면 되찾는다.
   - 듣기 직전에 알림을 준다: 짧은 알림음("삐" 한 번, `voice/CueTone`: ToneGenerator가 너무 작아서 0.15초 880Hz 소리를 앱이 직접 만들어 미디어 볼륨으로 재생, 크기는 최대의 80%로 TTS와 비슷하게)과 0.1초 진동(접근성 용도라 '터치 시 진동'이 꺼져도 울림)을 함께 주고 0.25초 뒤 마이크를 켠다. 탭·이어폰 버튼·질문 뒤 대답 듣기 모두 같다. 말하는 중에 누르면 말을 바로 끊고, 알림 뒤 듣기를 기다리는 중에 또 누르면 무시한다.
   - 화면을 1초 이상 길게 누르면 듣지 않고 바로 묘사(`input_type: "describe"`)를 요청한다(시끄러운 곳용). TalkBack에서는 두 번 탭하고 누르고 있기.
   - 화면을 세로로 밀면(방향 상관없음, TalkBack은 두 손가락) 사용법을 읽는다. 화면 높이의 1/5 이상 + 세로가 가로의 2배 이상(`sound/SoundModeSwipe.classify`). 가장자리는 OS 제스처가 먼저 가져가므로 사용법에서 "가운데에서 옆으로/위아래로 밀면"이라고 안내한다. 듣는 중에는 무시한다.
   - 뒤로가기(버튼·가장자리 제스처·TalkBack 제스처)를 하면 하던 일(말하기·듣기·생각하기)을 모두 멈춘다(생각하던 요청은 버리고 대화 기록에도 넣지 않음, 배경음은 끌 때만 멈춤). TalkBack 켜짐 + 버튼 내비게이션이면 진동 + "씨나리오가 종료돼요."를 읽고(최대 2초) 끈다. 그 밖에는 첫 번째에 "한 번 더 누르면 씨나리오가 종료돼요."(화면 글도), 3초 안에 두 번째면 말 없이 진동 후 끈다. 3초 안에 탭·듣기·생각하기·화면 밀기를 하면 기다리지 않는다. 버튼/제스처는 `Settings.Secure` `navigation_mode`(0·1 버튼, 2 제스처)로 판단하고, 못 읽으면 두 번 방식이다(`voice/BackExit`). 끌 때는 `finishAndRemoveTask()` 뒤 프로세스까지 끝내서 다시 켜면 처음 켠 것처럼 시작한다(진동 0.3초, 듣기 알림과 구분). 사용법에는 넣지 않는다.
4. 들은 말이 휴대폰 명령이면 앱이 바로 처리한다.
   - "사용법"/"도움말"/"사용 설명": 할 수 있는 일과 하는 법만 짧게 읽고 화면 아래쪽에 띄운다(묘사·주변 질문, 길게 누르기, 가로 밀기로 모드 변경, '자세한 사용법' 부르는 법). "자세한 사용법"/"사용법 자세히"/"자세한 도움말": 질문 예시와 이어 묻기, 5가지 모드 설명, 말로 모드 바꾸기('지켜봐줘'·'그만 봐' 포함), 자세히/간단하게 묘사해줘, 절전 모드, 기억과 '기억 지워줘', '보내줘'로 엽서 보내기와 '카톡으로 보내줘', 갤럭시 버즈 '대화 감지' 끄기 권장(켜져 있으면 버즈 탭이 앱으로 오지 않고 버즈에서만 처리돼 앱에서 제어할 수 없음), 세로 밀기로 사용법 다시 듣기를 읽는다. "다시"는 사용법에서 안내하지 않는다(기능은 그대로). 토론 기록: `docs/discussions/2026-11-30-usage-guide.md`. 다른 명령보다 먼저 검사한다(자세한 사용법이 먼저). "설명"만 있는 말과 "어떻게 써"는 사진 질문일 수 있어 에이전트로 보낸다.
     - 문구는 TalkBack 켜짐/꺼짐(두 번 탭, 두 손가락 밀기)과 음성 인식 가능 여부로 나눈다(`voice/UsageGuide`). 화면 글은 사용법 + 자세한 사용법 전체이고, TalkBack 상태가 바뀌면 바로 바뀐다. 다 읽어도 듣기를 저절로 켜지 않는다. "다시"의 대상(마지막 답변)은 바꾸지 않는다.
     - 사용법을 읽는 도중 TalkBack이 말을 시작하면 씨나리오 TTS가 멈추고 이어 읽지 않는다(읽기 시작 1초 안은 자동 발화로 보고 TalkBack을 멈춤, `voice/TalkBackPriority`). 그 밖의 안내는 TTS가 우선이다(끼어든 TalkBack을 멈춤).
   - "다시": 마지막 답변을 다시 낭독. "설정 열어줘": 시스템 앱 정보 화면. "처음부터": 대화 기록 초기화.
   - "기억 지워줘"("기억" 뒤 4글자 안에 "지워/삭제해/없애", 물음표나 "지우면"처럼 다른 꼴은 제외): 확인 없이 바로 본인 `memories` 행을 모두 지우고 `user_profile.summary`를 빈 글로 바꾼다(`agent/MemoryStore`). 프로필 비우기 실패는 로그만 남긴다. 대화 기록과 "다시" 대상은 그대로 둔다.
   - "보내줘"/"공유해줘"("보내·공유해" + "줘·줘요·주세요·줄래"로 끝나는 말, "기억 지워줘" 다음으로 다른 명령보다 먼저): 마지막 **묘사**(대화 답변 아님)의 순간을 엽서로 공유한다(`share/`).
     - 엽서: 사진(그 묘사에 보낸 1장) + 묘사 글(`description`, 없으면 `speech`) + 맨 아래 "12월 4일 · 씨나리오". 머리말·위치는 넣지 않는다(받는 사람이 "어디 갔어?"라고 물으며 대화가 이어지게). 같은 글을 `EXTRA_TEXT`로도 보낸다.
     - 사진은 describe 응답의 `photo_ok`가 true일 때만 넣는다. false면 이유(`photo_issue`)를 알려 주고 보내지 않는다("그래도 보내줘"도 막음). "글만 보내줘"/"사진 없이 보내줘"는 글 엽서, 다시 "묘사해줘"는 새 순간. 검사 결과가 없으면(서버 필드 없음, 대신 묘사, 사진 없음) 글 엽서로 보낸다. 규칙은 `share/SharePolicy`.
     - 안내 TTS를 다 읽은 뒤 공유 창(`Intent.createChooser`)을 연다. 생각하는 중이어도 이미 받은 마지막 묘사는 보낼 수 있다.
     - "카톡으로 보내줘"/"카카오톡으로 공유해줘"("카톡·카카오·까톡"이 있는 공유 명령, "카톡으로 글만 보내줘"도 됨): 공유 창 없이 `ACTION_SEND`를 카카오톡(`com.kakao.talk`)으로 바로 보내 친구 고르기 화면을 연다. 보낼지·무엇을 보낼지 규칙은 같고 안내 끝만 "카카오톡에서 보낼 친구를 골라 주세요."로 바뀐다. 카카오톡을 열 수 없으면 "카카오톡을 열 수 없어요. 보낼 앱을 고르는 창을 열게요." 뒤 공유 창을 연다(설치 여부는 `<queries>` 없이 열어 보고 판단). 받는 사람을 말로 고르기("엄마한테 보내줘")는 하지 않는다(카카오톡은 친구를 미리 고를 수 없고, 연락처 권한·잘못 보낼 위험).
     - 보내는 순간은 듣기를 시작한 때(`onListeningStarted`)의 마지막 묘사다(누르고 말하는 사이 새 묘사가 와도 이전 묘사). 공유 안내부터 공유 창이 열릴 때까지 도착한 응답은 TTS로 읽지 않고 화면 글·대화 기록·"다시"에만 남긴다.
   - "절전 모드 켜"/"배터리 절약 모드" / "절전 모드 꺼"("절전"·"절약"에 "꺼·끄·해제·그만·풀"이 있으면 끄기): 절전 모드를 켜고 끈다. 다른 명령보다 먼저 검사한다.
     - 절전 모드에서는 카메라 미리보기를 끄고(검은 화면, 창 밝기 0.01), 사진은 요청할 때만 YUV 프레임에서 1장 만든다(최대 1초 대기). 상태 패널에 "절전 모드"를 표시한다.
     - 말로 고른 것이 없으면 휴대폰 절전 모드를 따르고, 휴대폰 절전 모드가 바뀌면 말로 고른 것을 지우고 다시 따른다(바뀌면 TTS로 알림). 저장하지 않으므로 앱을 켜면 일반 모드로 시작한다(휴대폰이 절전 중이면 절전 모드로 시작하고 시작 안내 끝에 알림).
   - "환경음 모드"·"환경음 켜" / "배경음 모드"·"배경음 켜": `sound_mode`를 `ambient` / `music`으로 바꾼다.
   - "소리 꺼", "기본 모드(로 가줘/돌아가)", "소리 없이": 기본 모드(`off`)로 바꾼다. 화면과 안내에서는 `off`를 "기본 모드"라고 부른다.
   - "기본으로", "조용히": 명령처럼 말할 때만 기본 모드로 바꾸고("조용히 해줘", "기본으로 돌아가" 등), 질문이면 에이전트로 보낸다("여기 조용히 해야 하는 곳이야?" 등).
   - "소리 켜": 지난 모드가 `ambient`/`music`이면 그 모드로, `off`이거나 없으면 환경음으로 켠다.
   - 소리 없는 모드는 세 가지다(모두 `sound_mode` `off`, 지켜보기는 아래 따로). 묘사는 모두 TTS로 읽고, 질문 답변(speech)은 모드와 상관없이 같다.
     - **기본 모드(심플)**: 묘사를 1~2문장(60자 안팎)으로 짧게(사진에 무엇이 있는지 위주) 한다. 앱을 켜면 이 모드로 시작한다.
     - **감성 모드**: 3~4문장(120~150자)으로 빛·색감·질감·공기처럼 구체적인 분위기를 감성적으로 묘사한다. 환경음·배경음 모드의 묘사도 같다.
     - "심플 모드", "간단 모드"도 기본 모드 명령이다. "감성 모드": 감성 모드로(모드만 바꿈).
     - "간단하게/간단히/짧게 묘사해줘", "간단하게/간단히/짧게 말해줘": 기본 모드가 아니면 기본 모드로 바꾸고(소리도 멈춤) 바로 짧게 묘사한다.
     - "자세히/자세하게 묘사해줘", "자세히/자세하게 말해줘": 기본 모드면 감성 모드로 바꾸고 바로 자세히 묘사한다. 환경음·배경음 모드에서는 모드를 그대로 두고 묘사만 한다.
     - 모드를 바꾸며 묘사하면 안내를 한 번에 읽는다(예: "감성 모드로 바꿨어요. 잠시만요, 주변을 살펴볼게요."). "간단"·"자세히"만 있는 말은 에이전트로 보낸다.
     - 감성 모드는 앱 상태(`Session.emotional`)로만 두고 저장하지 않는다. DB `sound_mode`와 지난 모드에는 `off`로 남는다. 다른 모드 명령(기본·환경음·배경음·소리 켜)을 쓰면 풀린다.
     - 기본 모드면 에이전트 요청과 `describe-scene` 대신 묘사에 `detail: "brief"`, 그 밖에는 `"full"`을 보낸다. 화면 위쪽에는 "소리: 기본 모드" / "소리: 감성 모드"로 표시한다.
   - **지켜보기 모드(가칭, 이름은 `voice/UsageGuide.WATCH_MODE_NAME` 한 곳에서만 바꿈)**: 벤치처럼 한자리에서 폰을 앞으로 둔 동안 장면이 달라질 때만 한 문장으로 알린다(안전 보장 기능이 아니라 "주변 변화 알림"). `sound_mode` `off`이고 감성 모드처럼 앱 상태(`Session.watching`)로만 둔다(DB·지난 모드에는 `off`).
     - "지켜봐줘"/"지켜보기 모드"(물음표 있으면 제외, 묘사보다 먼저 검사해 "주변 지켜봐줘"도 여기로)로 켠다. 안내 "지켜보기 모드로 바꿨어요. 달라지는 게 있으면 알려 드릴게요. 그만하려면 '그만 봐'라고 하세요."를 다 읽은 뒤 첫 장면 한 문장을 읽는다(사진 1장 `watch` 요청, 이 사진이 비교 기준). 첫 사진은 `LatestFrameProvider.steady()`로 흔들리지 않은 것을 최대 1.5초 기다려 고른다(화면을 밀어 켜는 순간 손이 닿아 흔들리기 쉬움).
     - 휴대폰 안 감지(`camera/WatchMonitor`, 서버/AI 담당)가 바뀐 것 같다고 하면(CNN 임베딩 유사도 0.9 미만, 마지막 전송 뒤 5초 지남) `watch` 요청(`previous_image` 아까 + `image` 지금)을 보낸다(한 번에 하나, 10초 제한). `speech`가 빈 글이면 조용히, 아니면 알림음 없이 바로 읽고 화면·대화 기록(에이전트 말만)·"다시"에 남긴다. 알림은 대기 중일 때만 읽고 아니면 버린다. 실패는 알리지 않는다.
     - 듣기·생각·말하는 동안은 비교·요청을 쉬고(`pause`/`resume`, 폰 방향과 흔들림만 계속 봐 둠), 듣기를 시작하면 보내던 `watch` 요청을 취소한다. 지켜보는 중에도 탭·질문·묘사를 할 수 있다(묘사는 `brief`, "자세히/간단하게 묘사해줘"는 모드를 바꾸지 않고 그 묘사 길이만 바꿈).
     - 폰을 돌리거나 옮기면(20도 넘게 회전 또는 걸음, `camera/` 판단) 비교하지 않고, 1.5초 자리 잡은 뒤 새 기준 사진으로 `onMoved`가 온다. 보내던 요청을 버리고 그 사진으로 첫 장면 요청을 보내 "폰이 움직였어요. (지금 모습)"을 한 번에 읽는다(대화 기록·"다시"에는 장면 문장만). 사람이 떠났다고 잘못 알리지 않기 위해서다. 마지막 전송 뒤 5초 안에 자리 잡으면 버리지 않고 5초가 될 때까지 기다렸다가 알린다. 듣기·생각·말하는 동안 돌린 것도 알린다: 쉬는 동안 다른 곳을 향해 1.5초 넘게 머물렀으면 말이 끝나자마자(`resume`) 그 사진으로 `onMoved`가 오고, 아직 머무는 중이면 남은 시간만 기다린다. 질문하려고 폰을 입에 댔다가 원래 방향으로 내리면 20도 안쪽이라 알리지 않는다(센서로는 입에 댄 것과 다른 곳을 비춘 것을 가를 수 없어서 방향 차이로만 판단). 절전 모드는 쉬는 동안 사진이 없어 말이 끝난 뒤 판단한다.
     - 끝: "그만 봐"/"그만 보자"/"지켜보기 꺼·그만·끝"과 5분 지남은 "지켜보기를 마칠게요. 기본 모드로 돌아왔어요.", 뒤로가기 첫 번째는 "지켜보기를 마칠게요. 한 번 더 누르면 씨나리오가 종료돼요.", 앱 벗어남(공유 창 포함)은 말 없이. 다른 모드로 바꾸면 그 모드 안내만 읽는다. 끝나면 기본 모드다. 지켜보는 중이 아닐 때 "그만 봐"는 "지금은 지켜보고 있지 않아요."
   - 화면을 가로로 밀면(방향 상관없음) 다음 모드로 바꾼다: 기본 → 감성 → 지켜보기 → 환경음 → 배경음 → 기본(`sound/SoundModeSwipe`).
   - 모드를 바꾸면 TTS로 "환경음 모드로 바꿨어요"처럼 알리고 `user_settings.sound_mode`(DB)에 저장한다. 바꾼 모드(`off` 포함)는 "지난 모드"로 휴대폰 DataStore에도 저장한다. 화면 위쪽에 현재 소리 모드를 표시한다.
   - 앱을 켜면 항상 기본 모드로 시작하고 DB `sound_mode`도 `off`로 저장한다(지난 모드에는 기록하지 않음). 지난 모드가 `ambient`/`music`이면 시작 안내 끝에 "지난번에는 환경음 모드를 쓰셨어요. '환경음 켜'라고 말하면 다시 켜져요."(배경음이면 배경음)를 붙인다. 음성 인식을 못 쓰는 기기에는 붙이지 않는다.
5. 휴대폰 명령이 아니면 에이전트(`agent/`)로 보낸다. "묘사해줘"는 `describe`, 나머지 말은 `speech`. 최근 대화 6개(메시지 기준)와 현재 `sound_mode`를 같이 보낸다.
   - TTS "잠시만요, 주변을 살펴볼게요."(describe) 또는 "잠시만요, 생각해 볼게요."(speech) + 상태 "생각하는 중".
   - `BuildConfig.USE_FAKE_AGENT`(기본 false)라서 Edge Function `seenario-agent`를 부른다. `local.properties`에 `USE_FAKE_AGENT=true`를 넣으면 2초 뒤 가짜 응답이 온다.
   - 카메라 사진을 `LatestFrameProvider.forRequest()`에서 꺼내 `image`(base64 JPEG, 긴 변 768px)로 같이 보낸다. 카메라 준비 전이거나 권한이 없으면 `image` 없이 보낸다.
   - 사진은 듣기 알림 순간(탭·이어폰 버튼·대답 듣기, 앞 1.5초~뒤 0.7초)의 것을 먼저 쓴다. 폰 아래 마이크를 입에 대고 말하면 말이 끝난 순간 사진이 흔들리거나 바닥·턱을 찍기 때문이다. 후보 중 자이로로 가장 덜 흔들린 것을 고르고, 그것이 크게 흔들렸을 때(1.0 rad/s 초과)만 흔들리지 않은 지금 사진을 쓴다(`camera/FramePick`). 알림 사진은 한 번 쓰면 지우고 15초가 지나면 쓰지 않는다. 길게 눌러 묘사는 지금 사진을 쓴다(`clearCue`). describe에 사진이 없으면 서버가 400 `image_required`를 돌려주고, 앱은 아래 대신 묘사로 넘어간다.
   - 디버그 빌드에서는 Logcat `SEENARIO_AGENT`에 사진 포함 여부와 크기(KB)만 남긴다.
6. 응답의 `speech`는 TTS로 낭독(상태 "말하는 중"), `display`는 화면 아래쪽에 큰 글씨(24sp)로 표시 → 끝나면 "대기 중". 글 상자는 최대 화면 높이의 60%이고 검은 배경은 내비게이션 바 밑까지, 글은 바 위에서 끝난다(바 여백은 스크롤 바깥). 서버가 묘사를 190자 이내로 보내 스크롤 없이 한 번에 보이고, 사용법처럼 긴 글은 스크롤된다. `actions`(play_sound/stop_sound)는 `sound/SoundPlayer`가 실행한다(아래 Architecture의 `sound/` 설명).
   - `expects_reply`가 true면 다 읽은 뒤 알림(알림음 + 진동)을 주고 0.25초 뒤 한 번 듣는다(응답마다). 읽는 도중 끊기면(탭, 새 안내, TalkBack 양보, 앱 벗어남) 듣지 않고, 아무 말이 없으면 조용히 대기 중으로 돌아간다.
   - 생각하는 중에 에이전트로 갈 말(묘사·질문·자세히/간단하게 묘사·길게 누르기)이 오면 앞 요청을 취소하고, 답하지 못한 앞 말을 대화 기록(history)에 사용자 말로만 넣은 뒤 새 말을 보낸다. 에이전트가 두 말을 함께 보고 한 번만 답한다. 앞 응답과 늦게 온 대신 묘사 결과는 버린다. 휴대폰 명령은 원래대로 바로 처리한다(앞 요청은 그대로).
   - 사용자가 말하는 중(탭 알림 뒤 기다림 포함)에 대답이 오면 마이크를 끊지 않고 미뤄 둔다(`VoiceController.speakReply`). 듣기가 끝나면 아무 말 없음·인식 실패는 바로 읽고, 휴대폰 명령은 명령 안내 뒤에 읽는다. "다시"는 한 번만 읽고, "보내줘"는 읽지 않는다. 새 질문·묘사는 끼어들기와 같게 앞 대답을 버리고 앞 말만 대화 기록에 남긴다.
   - 실패: "주변을 살펴보지 못했어요. 다시 시도해 주세요." 안내. 전체 대기 시간은 20초를 넘지 않는다.
   - describe가 에러로 바로 실패하면 남은 시간 안에서 기존 `describe-scene`(`DescribeTrigger.request()` → 최신 프레임 → Gemini)으로 대신 묘사한다. 20초 시간 초과면 대신 묘사 없이 바로 실패 안내.
   - 음성 인식을 못 쓰는 기기: 탭하면 듣지 않고 바로 묘사를 요청한다.

### 원칙

- 사진은 저장하지 않는다. 캡처한 이미지는 묘사 요청에 쓰고, 엽서 공유를 위해 **마지막 묘사의 사진 1장만** 메모리(`Session.lastMoment`)에 둔다(새 묘사가 오면 바뀌고, 앱을 다시 켜면 사라짐).
  - "보내줘"로 공유할 때만 앱 캐시 `share/`에 엽서 파일 1장을 쓰고 FileProvider로 넘긴다. 갤러리에는 저장하지 않고, 다음 공유 전과 앱을 켤 때 지운다.
  - 사용자는 사진을 확인할 수 없으므로 서버 검사(`photo_ok`)를 통과한 사진만 보낸다.
- 모든 기능은 TalkBack과 음성만으로 사용 가능해야 한다. 새 UI 요소에는 의미 있는 contentDescription/semantics를 붙이고, 시각적 피드백에만 의존하지 않는다.
- 코드는 Kotlin + Jetpack Compose.

## Tech

Single-module Android app (`:app`, package `com.buzzerbeater.seenario`) built with Jetpack Compose + Material3, backed by Supabase (anonymous auth + Postgrest). minSdk 26, compile/targetSdk 37.

## Commands

Run from the repo root (`gradlew.bat` on Windows cmd/PowerShell, `./gradlew` in Git Bash).

```
./gradlew :app:assembleDebug                 # build debug APK
./gradlew :app:installDebug                  # build + install on connected device/emulator
./gradlew :app:testDebugUnitTest             # JVM unit tests (app/src/test)
./gradlew :app:testDebugUnitTest --tests "com.buzzerbeater.seenario.ExampleUnitTest"   # single test class
./gradlew :app:connectedDebugAndroidTest     # instrumented tests (app/src/androidTest), needs a device
./gradlew :app:lintDebug                     # Android lint
```

Runtime logs use the Logcat tag `SEENARIO` (e.g. `adb logcat -s SEENARIO`).

## Build setup

- **AGP 9 with built-in Kotlin**: there is no `org.jetbrains.kotlin.android` plugin; Kotlin compiler version comes from the `kotlin` entry in `gradle/libs.versions.toml` (used by the compose and serialization plugins). All dependencies/plugins go through that version catalog.
- **supabase-kt is pinned to 3.6.0 (Ktor 3.4.3)** because supabase-kt ≥3.7 is compiled with Kotlin 2.4 and won't compile against the project's Kotlin 2.2.x. Upgrade Kotlin first before bumping supabase-kt; keep `ktor` aligned with the version supabase-kt depends on.
- **Secrets**: `SUPABASE_URL` and `SUPABASE_ANON_KEY` are read from `local.properties` (git-ignored) in `app/build.gradle.kts` and exposed as `BuildConfig` fields. A fresh clone must add both to `local.properties` or the client gets empty strings.
- **Native libraries are arm64-v8a only** (`ndk { abiFilters }` in `app/build.gradle.kts`): MediaPipe (watch mode's on-device comparison) ships x86/x86_64/armeabi-v7a `.so` files that grew the debug APK from ~40 MB to ~96 MB. Real phones are 64-bit ARM; on an x86 emulator the watch comparison does not run. Agreed with the teammate.
- Release builds use the new `optimization {}` DSL with `packageScope` limited to `androidx.**`, `kotlin.**`, `kotlinx.**`; project keep rules live in `app/src/main/keepRules/`.

## Architecture

- `data/SupabaseProvider` — lazily-created singleton `SupabaseClient` with `Auth` and `Postgrest` installed. Auth persists the session on-device, so restarts reuse it.
- `data/UserSettingsRepository` — `ensureSignedIn()` waits for session restore (`awaitInitialization`) and signs in anonymously only if no session exists; `getOrCreate()` selects the user's `user_settings` row and inserts one with only `user_id` (letting DB defaults fill the rest) if missing. Row models are `@Serializable` data classes with `@SerialName` snake_case mapping.
- `MainActivity` runs that startup flow in `lifecycleScope` on first creation, logs `sound_mode` and passes the loaded settings to `SeenarioController.onSettingsLoaded()`, creates `SeenarioController`, shows `SeenarioScreen`, and forwards key events. Nothing else should live there.
- `SeenarioScreen.kt` — integration layer. `SeenarioController` wires `voice/` to `agent/` and `camera/`: phone commands (repeat, settings, reset, sound mode), agent requests with a 20 s total budget, describe fallback to `describe-scene` via `DescribeTrigger` when the agent errors, busy/error handling, and the combined camera+mic permission request with a spoken notice. A process-level `Session` object keeps the conversation history and sound mode across Activity recreation. `SeenarioScreen` composes the full-screen camera preview, the single tap layer (push-to-talk), the top status panel (status + current sound mode), and the bottom result text (liveRegion off when TTS already read it). It tracks TalkBack (`talkBackOn`, `TouchExplorationStateChangeListener` registered onStart/onStop) to pick the hint/usage text, and routes vertical swipes to `onSwipeUsage()`.
- `agent/` — `AgentModels` (request/response classes for the app ↔ agent contract, `InputType`, `SoundMode`, `AgentJson`), `AgentClient` (`create()` picks `FakeAgentClient` or `SupabaseAgentClient` by `BuildConfig.USE_FAKE_AGENT`, default false, overridable in `local.properties`), `FakeAgentClient` (sample responses after 2 s; in debug builds with an ambient/music mode it picks a random active `sounds` row and signs a 1-hour Storage URL via `StorageSigner`), `SupabaseAgentClient` (calls Edge Function `seenario-agent`), `ConversationHistory` (last 6 messages, in memory only).
- `sound/` — `SoundModeStore` saves `user_settings.sound_mode`. `LastSoundMode` keeps the "last mode" (every user change, `off` included) in DataStore via `LastSoundModeStorage`/`DataStoreLastSoundModeStorage`. `SoundModePolicy` holds the pure rules ("소리 켜" target, startup suggestion line). `SoundPlayer` runs agent sound actions (cache in `files/sounds/<sound_id>` via `SoundCache`, `MediaPlayerSoundEngine`, 2 s fades, volume max 0.5/default 0.4, ducked to 30% while TTS/TalkBack speaks, stops on default mode, ambient↔music switch, and `onStop`); rules live in `SoundPlaybackPolicy`. The one-time safety notice is recorded by `SoundNoticeStorage`. Logs use tag `SEENARIO_SOUND` (never the full URL).
- `share/` — `SharePolicy` (pure rules for "보내줘"/"글만 보내줘": photo postcard only when `photo_ok` is true, blocked with a reason when false, text postcard when unchecked), `PostcardRenderer` (Canvas → JPEG: photo, description, small date footer), `PostcardSharer` (with `kakao` it targets `com.kakao.talk` directly and returns `KAKAO_UNAVAILABLE` if that fails, so the controller announces it and opens the chooser; writes `cacheDir/share/postcard.jpg`, FileProvider `${applicationId}.fileprovider` with `res/xml/share_paths.xml`, `ACTION_SEND` chooser; clears the folder before each share and at startup). Logs use tag `SEENARIO_SHARE` (never the text or photo).
- `power/` — `PowerSavePolicy` (pure rules: effective state = user choice ?: system power save, TTS notices, startup line). `SeenarioController` tracks `PowerManager.isPowerSaveMode` with an `ACTION_POWER_SAVE_MODE_CHANGED` receiver (registered onStart/onStop), keeps the user choice in `Session.powerSaveChoice`, dims the window, and passes `powerSave` to `CameraStreamScreen` and the status panel.
- `voice/` — `VoiceController` (push-to-talk, media session, TTS via `speak()`), `MediaButtonClaim` (plays 0.3 s of silence with a `USAGE_MEDIA` AudioTrack when the media session starts so Android routes earbud buttons to it; no audio focus), `SpeechListener`, `TtsSpeaker` (speaks at the phone's default TTS rate × `SPEED_UP` 1.2, re-read per utterance so the user's own rate setting is kept; TalkBack's rate is untouched), `CommandParser` (phone commands; anything else is `UNKNOWN` and goes to the agent as speech), `UsageGuide` (startup greeting, hint, usage/detailed usage text by TalkBack state and familiarity), `GuideFamiliarity` (successful-launch counts per TalkBack state in DataStore `usage_guide`; once per process; `SeenarioController` records on `onVoiceInputRecognized()` and long-press describe), `BackExit` (pure back-to-exit rule: single press only for TalkBack + button navigation, otherwise twice within 3 s; `SeenarioController` registers an `OnBackPressedDispatcher` callback, calls `VoiceController.stopAll()`, and kills the process after `finishAndRemoveTask()`), `TalkBackPriority` (when TTS yields to TalkBack: only `yieldToTalkBack` speech such as the usage guide, after a 1 s grace). Commands reach other modules through `VoiceCommandListener`.
- `camera/` — `CameraStreamScreen` (preview + latest-frame capture on `DescribeTrigger` requests, no tap/text of its own; the screen is portrait-locked, so an `OrientationEventListener` maps the device tilt via `CameraOrientation.surfaceRotation()` to ImageAnalysis `targetRotation` (reapplied on rebind) so frames come out upright; with `powerSave` it binds ImageAnalysis only (YUV, no Preview) and `FrameStreamAnalyzer.onDemand` encodes a frame only on `requestFrame()`; in both modes the camera runs at ~15 fps — `CameraFrameRate.pick()` chooses from the device's supported ranges (fixed 10–15 preferred) and it is applied to Preview and ImageAnalysis via Camera2Interop `CONTROL_AE_TARGET_FPS_RANGE`), `FrameStreamAnalyzer`, `SceneDescriber` (calls Edge Function `describe-scene`; now used as the describe fallback). `LatestFrameProvider` (pass it to `CameraStreamScreen` as `latestFrames`; `latest()` returns the newest in-memory frame, or null before the camera is ready or after the camera screen is gone; `fresh()` returns it if under 1.5 s old, otherwise asks the camera for a new frame and waits up to 1 s; `markCue()` remembers the frames around the listen cue (keeps the last 3 frames, requests one in power save), `clearCue()` drops them, and `forRequest()` picks a cue frame by `FramePick` rules, else `fresh()`; logs tag `SEENARIO_CAMERA`, time offset and motion only). `MotionSensor` (gyroscope, peak rad/s over 250 ms, started/stopped with the camera screen) feeds `FrameStreamAnalyzer.motion`: the analyzer skips shaky moments (> 0.3 rad/s) for up to 2× the interval (power-save requests wait up to 0.4 s) and stores `CameraFrame.motion`. `SeenarioController` owns one (`frames`): `onListenCue()` calls `markCue()`, long-press describe calls `clearCue()`, and agent and sound requests put `forRequest()` in as `image` (base64 JPEG); when it returns null, the request is sent without `image`. `steady()` waits up to 1.5 s for a steady frame (watch mode's first scene). `MotionSensor` also tracks the game rotation vector and accelerometer step peaks (`StepWindow`), stored as `CameraFrame.orientation`/`steps`. Watch mode: `SceneComparer`/`SceneEmbedder` (MediaPipe ImageEmbedder + `assets/mobilenet_v3_small.tflite`, L2-normalized cosine similarity, small LRU cache), `WatchPolicy` (pure rules: threshold 0.9, 5 s min send interval, 5 min limit, turn > 20° or ≥ 4 step peaks in 4 s = phone moved, 1.5 s settle), `WatchMonitor` (compares new frames on its own thread; `onChange(previous, current)`, `onMoved(current)`, `onExpired()`; `pause()`/`resume()`/`markSent()`; while paused it only tracks orientation and shake).

## Database

`supabase/schema.sql` is the reference schema for `user_settings` and `memories` (both keyed to `auth.users`, RLS restricting rows to `auth.uid()`, `updated_at` trigger on `user_settings`), plus the shared read-only `sounds` catalog (ambient/music tracks; files live in the private Storage bucket `sounds`, rows point to them via `file_path`). In `sounds`, `tags` means "which situations it suits" (values from `SOUND_TAGS`), and `contains` means "which sounds are actually audible in the track" (kept as a record; not used when picking). `contains` is `text[] not null default '{}'`, limited to `birds`, `wind`, `rain`, `water`, `traffic`, `people`, `music`, `insects`, `fire`, and has a GIN index `sounds_contains_idx`. The live tables were created manually in the Supabase dashboard, so this file is not applied automatically — when changing the schema, give the user incremental SQL to run rather than re-running the whole file. Anonymous sign-ins must be enabled in the Supabase project.

Personal memory (incremental SQL `supabase/sql/20261204_memory_vector.sql`): pgvector (`extensions` schema); `memories.kind` (`visit` | `story`, default `story`) and `memories.embedding vector(768)`; table `user_profile(user_id pk, summary ≤1000 chars, updated_at)` with own-row RLS; function `match_memories(query, match_count, min_similarity, filter_kind, since)` (`security invoker`, only `auth.uid()` rows, returns `similarity = 1 - cosine distance`). No HNSW index yet (few rows per user).

## 에이전트 구조 (ReAct)

- 기본 모드(묘사)와 대화 모드를 하나로 합친다. 앱은 사용자 입력과 최신 카메라 사진을 Edge Function `seenario-agent`로 보낸다. 에이전트는 생각 → 도구 사용 → 판단을 최대 3번 반복한 뒤 답한다.
- 사진 촬영과 소리 재생은 앱이 맡는다. 서버는 응답의 `actions`로 무엇을 할지 지시만 한다.
- `seenario-agent`(서버 15초 제한)는 지금 **Gemini만** 쓴다. describe는 반복 없이 사진 → Gemini 1번 → 묘사이고(`detail`이 `brief`면 1~2문장 60자 안팎, `full`이면 3~4문장 120~150자로 글자 수를 지시. 같은 호출에서 엽서 공유용 사진 검사 `photo_ok`/`photo_issue`도 판단), 사진이 없으면 400 `image_required`라서 앱이 `describe-scene`으로 대신 묘사한다. speech는 Gemini 함수 호출로 최대 3번 반복하며, 소리 모드가 켜져 있으면 `pick_sound`/`stop_sound` 도구를 준다. sound(`sound_request.ts`)는 반복 없이 사진 → Gemini 1번(`tags`, `existing_sounds`만) → 곡 고르기이고, `speech`/`display`는 빈 문자열이다. `sound_mode`가 `off`면 400 `sound_mode_off`, 사진이 없으면 400 `image_required`. 곡 고르기는 describe·speech·sound 모두 `tools/sound.ts`를 쓰고(describe만 `current_sound_id`를 넘겨 지금 곡 유지 규칙을 적용), 고른 곡은 `actions`의 `play_sound`(volume 0.4)로 보낸다.
- Edge Function 공용 코드는 `supabase/functions/_shared/`에 있다: `gemini.ts`(여러 키 × 모델 시간차 호출. 키는 secret `GEMINI_API_KEY_<이름>`(또는 `GEMINI_KEY_<이름>`)마다 하나씩 두고, DB·로그에는 이름(예: `ojy1`)만 남긴다. 키는 모델마다 오늘(태평양 시간) 성공 요청이 가장 적은 것부터 쓴다. 모델 후보 순서는 secret `GEMINI_MODELS`로 바꿀 수 있고, 없으면 무료 한도가 넉넉한 Flash Lite부터 부른다. 2.5초 안에 답이 없으면 다음 모델을 같이 출발시킨다. 503·응답 없음(8초 넘게 답이 없다가 취소)·시간 초과는 그 모델을 모든 키에서 10분, 429는 그 키×모델만 Google이 알려 준 시간(하루 한도면 태평양 자정)까지, 키 오류(401/402 결제·크레딧/403/잘못된 키)는 그 키를 1시간 건너뛴다. 모든 키×모델이 건너뛰는 중이면 일시적인 이유(503·응답 없음·시간 초과)로 건너뛰던 것은 평소처럼 다시 부른다(429·키 오류는 계속 건너뜀). 429·키 오류면 같은 모델을 다음 키로 바로 다시 부른다. 생각 단계를 지원하지 않는 모델은 낮춰서 다시 보낸다), `model_status.ts`(키×모델별 건너뛰기와 오늘 요청 수·토큰 수를 테이블 `gemini_model_status`에 두어 모든 인스턴스가 함께 본다. `key_name`/`model`의 `*`는 "모든 키/모든 모델". 사용량 더하기는 DB 함수 `gemini_record_usage()`. service role로만 접근), `http.ts`(응답, 사용자 확인), `sound_pick.ts`(describe-scene의 음원 선택), `sound_tags.ts`.
- 기존 `describe-scene`은 대신 묘사용으로 남긴다. 요청 본문의 선택 `detail`이 `"brief"`면 1~2문장(60자 이내), 아니면 3~4문장(120~150자)으로 묘사하고, 190자를 넘으면 문장 끝에서 자른다. 현재 `describe-scene`은 `{ description, model }`을 돌려준다. `user_settings.sound_mode`가 `ambient`/`music`이면 `soundMode`, `tags`(`SOUND_TAGS` 값), `sound`도 함께 돌려준다. `sound`는 `{ id, title, mode, url(1시간 signed URL), loopable, tags }` 형태이고, 고르지 못하면 `null`이다. 앱(`SceneDescriber`)은 아직 이 값들을 로그로만 남긴다.
- **개인화 메모리**(`seenario-agent/memory.ts`, `memory_tools.ts`, `_shared/embedding.ts`): 사진은 저장하지 않고 글만 `memories`에 저장한다.
  - describe는 묘사와 같은 호출에서 `scene_summary`/`place_type`/`mood`를 받아 방문(`kind='visit'`)으로 백그라운드 저장한다(`EdgeRuntime.waitUntil`, 30분 안에 비슷도 0.9 이상인 방문이 있거나 사진 검사가 `blurry`면 건너뜀. `place_type`은 영문 소문자 한 단어로 정리). 사진 검사가 `blurry`면 기억을 잇는 질문 대신 다시 찍기 안내("사진이 흔들렸거나 어두워요. 폰을 멈추고 화면을 길게 눌러 다시 해 보세요.", `prompts.ts` `RETAKE_NOTE`)를 `speech` 끝에 붙인다(`description`에는 넣지 않음). `detail`이 `full`이고 최근 agent 말 2개가 질문이 아니고 4초 이상 남았으면, 장면 요약과 비슷한 지난 기억(비슷도 0.75 이상, 30분 안의 방문 제외)과 프로필로 "기억을 잇는 질문" 1문장(35자 안팎)을 만들어 묘사 뒤에 붙인다(기억이 없으면 취향 질문). 실패하면 묘사만 보낸다.
  - 화면 글 상자 한도(`_shared/text_length.ts` `SCREEN_MAX_CHARS` 190자, 한 줄 약 14자): AI는 글자 수를 정확히 지키지 못해서 서버가 한 번 더 맞춘다. 묘사가 넘으면 마지막 문장 끝에서 자르고(흐린 사진이면 다시 찍기 안내 자리를 남김, `fitDescription`), 묘사+질문이 넘으면 질문을 뺀다(`describeSpeech`). 엽서 글(`description`)도 잘린 묘사다. 잘리면 로그에 길이만 남긴다.
  - speech는 첫 라운드 전에 프로필과 사용자 말과 비슷한 기억을 찾아 system 프롬프트에 넣고(최대 1.5초), 기억 도구 `remember`(이야기 `kind='story'` 저장)/`update_profile`(프로필 전체 고쳐 쓰기)을 소리 모드와 상관없이 항상 준다.
  - 임베딩은 Gemini `embedContent`(secret `GEMINI_EMBED_MODEL`, 기본 `gemini-embedding-001`) 768차원, 키는 `gemini.ts`와 같은 secret을 쓴다. 실패하면 기억 없이 진행한다. 로그에 기억 글은 남기지 않는다.

### 앱 ↔ 에이전트 약속

요청:

```json
{
  "input": "string",
  "input_type": "speech | describe | sound | watch",
  "image": "base64 JPEG",
  "history": [{ "role": "user | agent", "text": "string" }],
  "sound_mode": "off | ambient | music",
  "detail": "brief | full (선택, 없으면 full)",
  "current_sound_id": "string (선택, 지금 틀고 있는 곡)",
  "previous_image": "base64 JPEG (선택, watch만)"
}
```

- `detail`은 묘사 길이다. 기본 모드면 `brief`(1~2문장, 60자 안팎), 감성·환경음·배경음 모드면 `full`(3~4문장, 120~150자). 묘사+질문·안내는 190자를 넘지 않는다. describe에만 쓰인다.
- `current_sound_id`: 앱이 지금 틀고 있는(받는 중 포함) 곡의 `sound_id`. 없으면 필드를 뺀다. describe에서 이 곡이 새 장면에도 어울리면 서버가 그대로 고른다(같은 곡이 오면 앱은 다시 시작하지 않음). speech·sound는 쓰지 않는다.
- `previous_image`: watch에서 비교할 아까 사진. 첫 요청(기준 장면)에는 없다. 다른 요청에서는 무시한다.
- 소리 모드는 사용자가 말로 고르며 기본값은 `off`다. 에이전트는 고른 모드 안에서만 음원을 고른다.

응답:

```json
{
  "speech": "string",
  "display": "string",
  "actions": [{
    "type": "play_sound | stop_sound",
    "sound_id": "string (선택)",
    "title": "string (선택)",
    "url": "signed URL (선택)",
    "volume": "number (선택)",
    "loopable": "boolean (선택)"
  }],
  "expects_reply": "boolean (선택)",
  "description": "string (선택, describe만)",
  "photo_ok": "boolean (선택, describe만)",
  "photo_issue": "face | personal_info | private_place | blurry (선택, describe만)"
}
```

- `expects_reply`: `speech`가 사용자에게 묻는 말(물음표)로 끝나면 `true`. 앱은 TTS를 다 읽은 뒤 알림음을 내고 한 번 더 듣는다. 없으면 `false`로 본다.
- `description`: describe 응답에만 있다. 기억을 잇는 질문을 붙이기 전의 묘사로, 앱은 엽서 글로 쓴다. 질문이 없으면 `speech`와 같다. 앱은 없으면 `speech`를 쓴다.
- `photo_ok` / `photo_issue`(엽서 공유용 사진 검사): describe 응답에만, 모든 모드(brief 포함)에서 묘사와 같은 Gemini 호출로 판단한다. 공유해도 되면 `photo_ok: true`. 아니면 `photo_ok: false`와 이유 코드 하나를 보낸다.
  - 이유 코드는 `face`(주인공처럼 크게 찍혀 생김새가 또렷한 얼굴. 얼굴이 사진 높이의 약 1/10 이상이거나 사람에게 초점. 풍경 속 작은 사람은 얼굴이 보여도, 아이여도 통과. 뒷모습도 통과), `personal_info`(읽을 수 있는 개인정보), `private_place`(화장실·탈의실·진료실 등), `blurry`(흔들림·어두움·흐림)이고, 여러 개면 이 순서에서 앞의 것 하나만 보낸다. `personal_info`·`private_place`는 애매하면 `false`다(`face`는 얼굴 크기로만 판단).
  - 판단을 못 받았으면(필드 누락, 파싱 실패, `false`인데 이유 코드가 없음) 두 필드를 모두 뺀다. 앱은 필드가 없으면 "확인 못 함"으로 본다. speech·sound 응답과 `describe-scene`에는 없다. 로그에는 코드만 남긴다.

#### input_type `"watch"` (지켜보기 모드의 장면 변화)

- 요청: `{ "input_type": "watch", "input": "", "image", "previous_image"(첫 요청엔 없음), "history", "sound_mode": "off" }`
- 서버(`watch.ts`, 8초 제한, Gemini 1번): 사진 1장이면 지금 모습 한 문장, 2장이면 의미 있는 변화일 때만 한 문장이고 아니면 `speech`는 빈 문자열. 의미 있는 변화는 사람·동물·탈것의 나타남·사라짐·다가옴, 새 행동, 그리고 움직이는 장면 안의 변화(수·놀이가 바뀜, 눈에 띄는 순간)다. "같은 일을 계속함"은 가만히 있는 경우만 변화가 아니고, 배경이 대부분 다르면(폰을 돌림) 사람이 나타났다·떠났다고 말하지 않는다(`prompts.ts` `watchInstruction`). 비교 요청에는 `history`의 최근 에이전트 말 3개를 함께 넣어 같은 말을 되풀이하지 않게 한다. `actions`는 비어 있고 `expects_reply`는 false. 기억 저장·곡 고르기·사진 검사는 하지 않는다. 사진이 없으면 400 `image_required`.

#### input_type `"sound"` (소리만 고르는 요청)

- 소리 모드를 켤 때 소리만 고르는 요청이다. 묘사 문장을 만들지 않고 Gemini를 1번만 부른다.
- 요청: `{ "input_type": "sound", "image", "sound_mode": "ambient | music", "history"(선택), "input": "" }`
- 응답: `{ "speech": "", "display": "", "actions": [play_sound] 또는 [] }`
- `sound_mode`가 `off`면 400, 사진이 없으면 400 `image_required`, 어울리는 소리가 없으면 `actions`는 빈 배열이다.
- 서버 처리(서버 담당): 사진에서 `SOUND_TAGS` 태그와 `existing_sounds`를 뽑고 `tools/sound.ts`의 `pickSound`를 부른다.
- 앱 처리(앱 담당): 모드를 켤 때 조용한 소리 요청으로 보내고, `speech`는 읽지 않는다.

### 소리 고르기 도구 (`tools/sound.ts`, 앱 담당)

- 지금 `describe-scene` 안에 있는 음원 선택 로직(`pickSound`)을 에이전트 단계에서 `supabase/functions/seenario-agent/tools/sound.ts`로 옮긴다. 이 로직은 `SOUND_TAGS` 기반으로 같은 mode의 음원 중 겹친 태그 비율(겹친 태그 수 ÷ 그 음원의 태그 수)이 가장 높은 것을 고르고, 동점이면 무작위로 고르며, 하나도 겹치지 않으면 고르지 않는다.
- 태그 목록 `SOUND_TAGS`는 현재 `supabase/functions/_shared/sound_tags.ts`에 있다. `sounds.tags`와 Gemini 태그는 이 목록의 영문 소문자 단어만 쓴다.
- `sounds.tags`는 "어울리는 상황"(`SOUND_TAGS`)이고, `sounds.contains`는 "음원에 실제로 들리는 소리"다. 고를 때 점수는 `tags`로 매긴다. `contains`는 기록으로만 두고 고르기에는 쓰지 않는다.
- 입력: `{ "mode": "ambient" | "music", "tags": SOUND_TAGS 안의 값 배열, "existing_sounds": Gemini가 사진으로 짐작한, 주변에서 날 것 같은 소리 종류 배열 }`
  - `existing_sounds` 값은 `contains`와 같은 목록을 쓴다: `birds`, `wind`, `rain`, `water`, `traffic`, `people`, `music`, `insects`, `fire`.
- 선택 입력 `current_sound_id`: 지금 곡이 아래 제외 규칙을 통과한 후보에 있고 점수가 최고점의 70%(`KEEP_RATIO`) 이상이면 그 곡을 그대로 고른다(동점 무작위보다 먼저). 같은 방에서 다시 묘사해도 곡이 바뀌지 않고, 장소를 옮겨 점수가 크게 떨어지면 바뀐다.
- 출력: `{ "sound_id", "title", "url"(1시간 signed URL), "loopable" }` 또는 `null`
- `existing_sounds`로는 음원을 빼지 않는다(실제 주변 소리와 겹쳐도 튼다). 예전에는 `contains`와 겹치면 뺐지만, 앱은 소리를 보내지 않아 사진만 보고 한 짐작이라 자주 틀렸다(새 사진만 보고 새소리 곡이 빠짐, 카페 스피커 쪽을 보면 배경음이 모두 빠짐). 입력 형식과 Gemini가 뽑는 값은 그대로 둔다.

## 파일 담당

- **앱 담당**: `voice/`, `agent/`, `sound/`, `share/`, `SeenarioScreen.kt`, `supabase/functions/seenario-agent/tools/sound.ts`, Storage 음원
- **서버/AI 담당**: `camera/`, `supabase/functions/seenario-agent/`의 나머지, `describe-scene`, `schema.sql`과 DB 변경
- **공용(수정 전 서로 알리기)**: `MainActivity.kt`, `AndroidManifest.xml`, `libs.versions.toml`, `build.gradle.kts`, `CLAUDE.md`

## 작업 범위와 확인 규칙 (Claude는 반드시 지킬 것)

- 요청받은 범위만 작업한다. 요청에 없는 기능, 명령, 모드, 화면은 삭제하거나 동작을 바꾸지 않는다.
- 요청을 두 가지 이상으로 해석할 수 있으면, 작업을 시작하기 전에 어떻게 이해했는지 설명하고 사용자에게 확인받는다.
- 아래 작업은 요청에 명확히 적혀 있지 않으면 하기 전에 반드시 물어본다.
  - 기존 기능, 명령, 모드, 파일 삭제
  - DB 테이블, 컬럼, 제약 조건 변경
  - 앱-에이전트 약속(요청/응답 형식) 변경
  - 다른 사람 담당 폴더나 공용 파일 수정
- 더 좋은 방법이 떠오르면 바로 적용하지 말고 "제안"으로 먼저 알린다.
- 작업 결과를 보고할 때 "요청과 다르게 한 부분"과 "요청에 없었지만 추가한 부분"을 따로 구분해서 적는다.
- 변경 범위가 큰 작업은 plan mode로 계획을 먼저 보여주고 승인받는다.

## Git 협업 규칙 (Claude는 반드시 지킬 것)

- **언어**: 사용자에게 하는 답변과 PR 제목/본문은 한국어로 쓴다.
- **master**: 최종 배포/경진대회 제출용. 절대 직접 커밋, 푸시, 병합하지 않는다.
- **dev**: 통합 테스트용. 직접 커밋하거나 병합하지 않고, 반드시 PR로만 합친다.
- **작업 시작 전**: `git checkout dev` → `git pull origin dev` → 새 브랜치 생성.
- **브랜치 이름**: `feat/기능명`(새 기능), `fix/내용`(버그), `chore/내용`(설정). 예: `feat/camera`, `feat/vui`, `feat/audio`
- **작업이 끝나면**: 내 브랜치를 푸시하고 dev로 가는 PR을 만든다. 병합은 팀원이 확인한 뒤 사람이 직접 한다.
- 현재 브랜치가 master나 dev인 상태에서 코드 수정을 요청받으면, 먼저 알맞은 브랜치를 만들자고 제안한다.
- **커밋 메시지 태그**: `[Feat]` 새 기능, `[Fix]` 버그 수정, `[UI]` 레이아웃/디자인, `[Refactor]` 기능 변화 없는 구조 개선, `[Chore]` 라이브러리/빌드 설정/.gitignore 등. 메시지는 한국어로 쓴다.
- **코드 겹침 방지**: 위 "파일 담당"에 따라 자기 담당 파일만 수정한다. 공용 파일(`MainActivity.kt`, `AndroidManifest.xml`, `libs.versions.toml`, `build.gradle.kts`, `CLAUDE.md`)은 수정 전에 서로 알리고, 꼭 필요한 최소한만 수정한다.
- **보안**
  - Supabase URL과 publishable key는 `local.properties`에만 둔다.
  - Gemini/Claude API 키 같은 비밀 키는 Supabase Edge Function secrets에만 둔다. 앱 코드, `build.gradle.kts`, `local.properties`에는 절대 넣지 않는다.
  - 커밋 전에는 스테이징된 파일에 키가 없는지 확인한다.
