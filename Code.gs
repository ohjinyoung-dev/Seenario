/**
 * Seenario 설문 응답 저장용 Google Apps Script
 *
 * 1) 구글 시트를 새로 만들고 [확장 프로그램] > [Apps Script]를 연다.
 * 2) 이 코드를 붙여넣고 저장한다.
 * 3) [배포] > [새 배포] > 유형 "웹 앱"
 *      - 실행 사용자: 나
 *      - 액세스 권한: 모든 사용자
 * 4) 나온 웹 앱 URL을 index.html의 CONFIG.endpoint에 넣는다.
 *
 * 응답은 '응답' 시트에 한 줄씩 쌓인다. 개인정보는 받지 않는다.
 */
function doPost(e) {
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    const data = JSON.parse(e.postData.contents);
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const res = ss.getSheetByName('응답') || ss.insertSheet('응답');
    if (res.getLastRow() === 0) res.appendRow(['제출 시각'].concat(data.keys));
    res.appendRow([new Date()].concat(data.keys.map(function (k) {
      return String(data.answers[k] || '');
    })));
    return ContentService.createTextOutput('ok');
  } finally {
    lock.releaseLock();
  }
}
