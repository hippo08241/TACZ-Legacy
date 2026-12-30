# 시험용 모드 (tacz_harness)

자동 시험, 화면 캡처, 다른 모드와의 호환 점검 코드는 별도의 모드에 있다. 배포 jar에는 들어가지 않는다.

| 위치 | 내용 |
|---|---|
| `src/harness/kotlin/com/tacz/legacy/harness/` | 모드 시작점(`TaczHarness`), 서버 쪽 시나리오(`FocusedSmokeRuntime`), 캡처용 값(`CaptureOverrides`) |
| `…/harness/client/` | 클라이언트 시나리오(`FocusedSmokeClientHooks`), 화면 캡처(`GuiParityCapture`), 개조 화면 조작, 장면별 코드 |
| `…/harness/client/compat/` | 다른 모드와 함께 돌리는 점검(`mouse`, `materials`, `hurt`, `combat`) |
| `src/harness/java/com/tacz/legacy/harness/mixin/` | 본체를 들여다보거나 캡처용 값으로 바꾸는 믹스인 |

## 실행

```bash
# 개발 클라이언트: 화면 캡처와 시나리오. 켜는 항목은 스크립트의 환경 변수(FOCUSED_SMOKE_*)
bash scripts/runclient_focused_smoke.sh
# 시험용 모드만 넣고 직접 조작
./gradlew runClient -Dtacz.harness=true
# 실제 포지·Cleanroom 클라이언트에서 배포 jar와 함께 (docs/COMPATIBILITY.md)
./gradlew build && SCENES='world_.*' scripts/compat/run_client.sh 이름 필수모드.jar ...
```

- `./gradlew runClient`에 `tacz.focusedSmoke`나 `tacz.harness`를 주지 않으면 시험용 모드가 빠진, 배포판과 같은 상태로 실행된다.
- 실제 게임용 jar는 `./gradlew reobfHarnessJar`가 `build/harness/`에 만든다. 본체의 내부 이름을 직접 쓰므로 **같은 코드로 만든 배포 jar와만** 맞는다.
- 믹스인은 `-Dtacz.focusedSmoke=true`일 때만 들어간다.

## 규칙

- 본체(`src/main`)에는 시험용 속성, 로그, 분기를 넣지 않는다. `./gradlew check`의 `checkReleaseContents`가 배포 jar를 열어 확인한다.
- 본체에서 무언가를 봐야 하면 순서대로 쓴다: ① 이미 있는 이벤트나 `internal` 함수 → ② 하네스의 믹스인. 믹스인은 본체 이름이 바뀌면
  시작할 때 바로 실패하므로(`"required": true`) 조용히 빗나가지 않는다.
- 유닛 테스트(`src/test`)는 본체와 시험용 모드의 `internal` 멤버를 모두 쓸 수 있다.
