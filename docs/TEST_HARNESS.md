# 시험용 모드 (tacz_harness)

자동 시험, 화면 캡처, 다른 모드와의 호환 점검 코드는 별도의 모드에 있다. 배포 jar에는 들어가지 않는다.

| 위치 | 내용 |
|---|---|
| `src/harness/kotlin/com/tacz/legacy/harness/` | 모드 시작점(`TaczHarness`), 서버 쪽 시나리오(`FocusedSmokeRuntime`), 캡처용 값(`CaptureOverrides`) |
| `…/harness/client/` | 클라이언트 시나리오(`FocusedSmokeClientHooks`), 화면 캡처(`GuiParityCapture`), 개조 화면 조작, 장면별 코드 |
| `…/harness/client/compat/` | 다른 모드와 함께 돌리는 점검(`mouse`, `materials`, `hurt`, `combat`) |
| `src/harness/java/com/tacz/legacy/harness/mixin/` | 본체를 들여다보거나 캡처용 값으로 바꾸는 믹스인 |

## 실행

| 스크립트 | 하는 일 |
|---|---|
| `scripts/runclient_smoke.sh [제한 시간(초)]` | 개발 클라이언트가 끝까지 켜지는지만 확인. 시험용 모드는 쓰지 않음 |
| `scripts/runclient_focused_smoke.sh [제한 시간(초)]` | 개발 클라이언트에서 월드를 만들고 사격, 재장전, 폭발 등을 자동으로 실행. 아래 환경 변수로 항목을 고름 |
| `scripts/compat/run_client.sh 이름 모드.jar …` | 실제 포지나 Cleanroom 클라이언트에서 배포 jar를 다른 모드와 함께 실행([`COMPATIBILITY.md`](COMPATIBILITY.md)) |

```bash
# 기본 시나리오 (M4A1과 RPG-7)
bash scripts/runclient_focused_smoke.sh
# 이름이 정규식에 맞는 화면을 캡처
FOCUSED_SMOKE_PARITY_OUT=$PWD/run/shots FOCUSED_SMOKE_PARITY_ONLY='world_.*|aim_.*' FOCUSED_SMOKE_PASS_DELAY_SECONDS=120 \
  FOCUSED_SMOKE_DISABLE_EXPLOSIVE=true FOCUSED_SMOKE_REFIT_PREVIEW=true FOCUSED_SMOKE_PASS_AFTER_REFIT=true \
  bash scripts/runclient_focused_smoke.sh
# 시험용 모드만 넣고 직접 조작
./gradlew runClient -Dtacz.harness=true
# 배포 jar로 캡처
./gradlew build && SCENES='world_.*' scripts/compat/run_client.sh 이름 필수모드.jar ...
```

- 로그는 `build/smoke-tests/`에 남는다. 통과하면 `[FocusedSmoke] PASS`, 실패하면 `[FocusedSmoke] FAIL reason=…`이 찍힌다.
- 시험 월드(`run/saves/tacz_focused_smoke_auto`)는 지우지 않고 다시 쓴다. 다른 모드를 넣었다가 뺀 뒤에는 "없는 모드" 확인 창에서 멈추므로, 월드를 지우거나
  `FOCUSED_SMOKE_WORLD_FOLDER`로 다른 이름을 준다.
- `./gradlew runClient`에 `tacz.focusedSmoke`나 `tacz.harness`를 주지 않으면 시험용 모드가 빠진, 배포판과 같은 상태로 실행된다.
- 실제 게임용 jar는 `./gradlew reobfHarnessJar`가 `build/harness/`에 만든다. 본체의 내부 이름을 직접 쓰므로 **같은 코드로 만든 배포 jar와만** 맞는다.
- 믹스인은 `-Dtacz.focusedSmoke=true`일 때만 들어간다.

## 환경 변수

`scripts/runclient_focused_smoke.sh`가 읽는다. 따로 적지 않은 것은 `true`로 켠다. 전체 목록은 스크립트에 있다.

### 화면 캡처

게임 안에서 직접 저장하는 `PARITY` 방식을 쓰면 창 관리자나 화면이 없어도 된다. 장면 이름은 `GuiParityCapture`에 있다.

| 변수 | 내용 |
|---|---|
| `FOCUSED_SMOKE_PARITY_OUT` | 그림을 저장할 폴더. 시나리오를 통과한 뒤 장면을 차례로 찍음 |
| `FOCUSED_SMOKE_PARITY_ONLY` | 찍을 장면 이름의 정규식 (비우면 전부) |
| `FOCUSED_SMOKE_PASS_DELAY_SECONDS` | 통과한 뒤 게임을 켜 둘 시간(초). 기본 0이라, 정하지 않으면 장면을 찍기 전에 꺼짐. 장면 하나에 3~5초쯤 걸리고, 로그에 `PARITY_DONE`이 찍히면 다 찍은 것 |
| `FOCUSED_SMOKE_CLIENT_ARGS` | 창 크기 등 클라이언트 인자. 예: `--width 1708 --height 960` |
| `FOCUSED_SMOKE_WORLD_TIME` | 월드 시각. 정하면 시간과 날씨도 멈춤 (`18000`은 자정) |
| `FOCUSED_SMOKE_THIRD_PERSON_VIEW` | 0 1인칭, 1 뒤, 2 앞 |
| `FOCUSED_SMOKE_LOOK_PITCH` | 시선의 위아래 각도 |
| `FOCUSED_SMOKE_MUZZLE_FLASH_HOLD_MS`, `FOCUSED_SMOKE_PARTICLE_TIME_SCALE` | 총구 화염을 보여 주는 시간, 입자의 진행 속도 |
| `FOCUSED_SMOKE_BULLET_SPEED_MULTIPLIER`, `FOCUSED_SMOKE_TRACER_SIZE_MULTIPLIER`, `FOCUSED_SMOKE_TRACER_LENGTH_MULTIPLIER` | 탄속과 궤적 크기. 궤적을 찍기 쉽게 늦추거나 키움 |

창을 밖에서 찍는 방법도 있다. `FOCUSED_SMOKE_SCREENSHOT=true`로 켜며, `scripts/capture_window.sh`가 Hyprland의 `hyprctl`, `jq`, `grim`을 쓴다.
다른 환경에서는 `FOCUSED_SMOKE_SCREENSHOT_SCRIPT`로 캡처 스크립트를 바꾼다. 찍는 시점은
`FOCUSED_SMOKE_SCREENSHOT_PLAN='이름|로그 정규식|지연(초);…'`으로 정한다.

### 시나리오

| 변수 | 내용 |
|---|---|
| `FOCUSED_SMOKE_REGULAR_GUN`, `FOCUSED_SMOKE_EXPLOSIVE_GUN` | 쓸 총의 ID. 폭발 총을 빼려면 `FOCUSED_SMOKE_DISABLE_EXPLOSIVE` |
| `FOCUSED_SMOKE_ATTACHMENTS` | 미리 달 부착물 ID(쉼표로 구분). 전부 빼려면 `FOCUSED_SMOKE_DISABLE_ATTACHMENTS` |
| `FOCUSED_SMOKE_SURVIVAL`, `FOCUSED_SMOKE_REAL_AMMO`, `FOCUSED_SMOKE_EMPTY_START` | 서바이벌, 실제 탄약 소비, 빈 탄창으로 시작 |
| `FOCUSED_SMOKE_SPAWN_HIT_TARGET`, `FOCUSED_SMOKE_HIT_TARGET_DISTANCE`, `FOCUSED_SMOKE_SIDE_TARGETS` | 맞힐 표적, 거리(칸), 양옆에 더 세울 수 |
| `FOCUSED_SMOKE_AUTO_ADS`, `FOCUSED_SMOKE_HOLD_AIM_AFTER_PASS` | 조준하고, 통과한 뒤에도 조준을 유지 |
| `FOCUSED_SMOKE_REFIT_PREVIEW`, `FOCUSED_SMOKE_REFIT_TYPE`, `FOCUSED_SMOKE_REFIT_ATTACHMENT` | 개조 화면을 열어 고른 칸에 부착물을 장착 |
| `FOCUSED_SMOKE_PASS_AFTER_ANIMATION`, `FOCUSED_SMOKE_PASS_AFTER_ADS`, `FOCUSED_SMOKE_PASS_AFTER_REFIT` | 그 단계까지만 확인하고 통과 |
| `FOCUSED_SMOKE_SKIP_INSPECT`, `FOCUSED_SMOKE_SKIP_RELOAD` | 검사나 재장전 단계를 건너뜀 |
| `FOCUSED_SMOKE_CRAFT`, `FOCUSED_SMOKE_CRAFT_BLOCK_ID`, `FOCUSED_SMOKE_CRAFT_PREVIEW_RECIPE` | 제작대를 놓고 제작. 제작대 종류, 미리 볼 제작법 |

### 하나씩 확인하는 시험

| 변수 | 확인하는 것 |
|---|---|
| `FOCUSED_SMOKE_GUN_SWEEP` | 모든 총을 들어 표시 파일, 상태 머신, 검사 동작에 오류가 없는지 |
| `FOCUSED_SMOKE_RPM_TEST` | 연사 속도와 서버의 판정 |
| `FOCUSED_SMOKE_GHOST_STRESS` | 발사 동작만 나오고 총알이 나가지 않는 일이 없는지 |
| `FOCUSED_SMOKE_RELOAD_INTERRUPT`, `FOCUSED_SMOKE_RELOAD_CANCEL`, `FOCUSED_SMOKE_RELOAD_SPRINT_SPAM` | 재장전 중단, 취소, 재장전 중 달리기 연타 |
| `FOCUSED_SMOKE_PAUSE_TEST` | 재장전 중 일시정지 |
| `FOCUSED_SMOKE_UNLOAD_TEST`, `FOCUSED_SMOKE_ZOOM_TEST`, `FOCUSED_SMOKE_CRAWL_TEST` | 탄 빼기, 배율 전환, 엎드리기 |
| `FOCUSED_SMOKE_FOV_TEST`, `FOCUSED_SMOKE_HURT_TILT_TEST` | 총을 들었을 때의 시야각, 맞았을 때의 화면 기울기 |
| `FOCUSED_SMOKE_OTHER_MUZZLE_TEST`, `FOCUSED_SMOKE_GUN_SHOW_TEST` | 다른 사수의 총구 화염, 등과 허리에 멘 총 |
| `FOCUSED_SMOKE_PACK_RELOAD_TEST` | `/tacz reload` |
| `FOCUSED_SMOKE_DISPLAY_CASE_TEST` | 진열장, 거치대, 보관함, 표적의 상호작용 |
| `FOCUSED_SMOKE_CONFIG_SCREEN_TEST`, `FOCUSED_SMOKE_TOOLTIP_PREVIEW` | 설정 화면, 툴팁 |
| `FOCUSED_SMOKE_MULTIPART`, `FOCUSED_SMOKE_SRP_BECKON` | 여러 부위로 된 몹(엔더 드래곤, SRP)의 피해 횟수 |
| `FOCUSED_SMOKE_SCRIPT_RECIPE_TEST` | CraftTweaker·GroovyScript 제작법 |

### 다른 모드와 소리

| 변수 | 내용 |
|---|---|
| `FOCUSED_SMOKE_MODS` | 개발 클라이언트에 넣을 모드. 예: `curse.maven:이름-프로젝트:파일,…` |
| `FOCUSED_SMOKE_WITH_HEI`, `FOCUSED_SMOKE_WITH_CRAFTTWEAKER`, `FOCUSED_SMOKE_WITH_GROOVYSCRIPT`, `FOCUSED_SMOKE_WITH_AQUA_ACROBATICS`, `FOCUSED_SMOKE_WITH_SRP` | 자주 쓰는 모드를 이름으로 넣음 |
| `TACZ_AUDIO_BACKEND` | `diagnostic`(기본, 재생 요청만 기록), `null`(재생 안 함), `vanilla-minecraft`(실제 재생) |
| `TACZ_AUDIO_PREFLIGHT_STRICT` | 없거나 깨진 소리가 있으면 실패로 처리 |

## 규칙

- 본체(`src/main`)에는 시험용 속성, 로그, 분기를 넣지 않는다. `./gradlew check`의 `checkReleaseContents`가 배포 jar를 열어 확인한다.
- 본체에서 무언가를 봐야 하면 순서대로 쓴다: ① 이미 있는 이벤트나 `internal` 함수 → ② 하네스의 믹스인. 믹스인은 본체 이름이 바뀌면
  시작할 때 바로 실패하므로(`"required": true`) 조용히 빗나가지 않는다.
- 유닛 테스트(`src/test`)는 본체와 시험용 모드의 `internal` 멤버를 모두 쓸 수 있다.
