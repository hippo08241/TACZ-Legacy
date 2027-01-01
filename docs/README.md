# 문서 안내

| 문서 | 내용 | 언제 고치나 |
|---|---|---|
| [`DIFFERENCES.md`](DIFFERENCES.md) | 원작과 일부러 다르게 둔 것, 옮기지 않은 기능 | 원작과 다르게 동작하도록 정했을 때 |
| [`ADDONS.md`](ADDONS.md) | 에드온의 내용과 설정, 원본 에드온과 다른 점 | 에드온을 바꿨을 때 |
| [`COMPATIBILITY.md`](COMPATIBILITY.md) | 함께 확인한 모드와 버전, 알려진 한계, 다시 확인하는 방법 | 다른 모드의 처리를 바꾸거나 다시 확인했을 때 |
| [`TEST_HARNESS.md`](TEST_HARNESS.md) | 자동 시험과 화면 캡처 실행 방법 | 시험 항목이나 환경 변수를 바꿨을 때 |
| [`REFACTORING.md`](REFACTORING.md) | 파트별로 고친 내용과 확인 방법(P1~P13) | 큰 작업을 마쳤을 때 |
| [`../Todo.md`](../Todo.md) | 남은 일, 아직 확인하지 못한 것 | 일이 생기거나 끝났을 때 |
| [`../README.md`](../README.md) | 설치, 함께 쓰는 모드, 제작법 스크립트 | 사용자에게 보이는 것이 바뀌었을 때 |

## 저장소 구조

| 위치 | 내용 |
|---|---|
| `src/main/kotlin/com/tacz/legacy/` | 게임 코드 대부분 |
| `…/api/` | 다른 모드와 총기 팩 스크립트가 쓰는 인터페이스와 이벤트 |
| `…/common/` | 서버와 클라이언트가 함께 쓰는 코드: 사격자 상태와 총알(`entity`), 건팩 읽기(`resource`), 패킷(`network`), 아이템과 블록, 제작, 설정 |
| `…/client/` | 입력과 사격 조율(`gameplay`), 1인칭과 카메라(`event`), 렌더러, 화면, 입자, 소리 |
| `…/addon/<에드온>/` | 켜고 끌 수 있는 에드온. 목록은 `Addons.kt`, 번역과 그림은 `assets/tacz_addons`, `assets/tacznpcs` |
| `…/integration/<모드>/` | 다른 모드와의 연동. 배치 규칙은 `COMPATIBILITY.md` |
| `src/main/java/com/tacz/legacy/` | 원작의 자바 코드를 옮긴 모델과 애니메이션(`client/model`, `client/animation`, `api/client/animation`), 표시 파일 자료형, 믹스인 |
| `src/main/resources/assets/tacz/` | 원작 에셋. 기본 총기 팩은 `custom/tacz_default_gun` |
| `src/harness/` | 자동 시험용 모드. 배포 jar에 들어가지 않음 |
| `src/test/` | 유닛 테스트 |
| `scripts/` | 자동 시험과 호환성 확인 스크립트 |

## 개발 규칙

- **원작이 기준이다.** 이름이 같은 기능은 원작과 똑같이 움직여야 한다. 다르게 둘 때는 이유와 함께 `DIFFERENCES.md`에 적는다.
- **원작 에셋은 고치지 않는다.** 그림, 모델, 소리, 번역문, 기본 총기 팩은 CC BY-NC-ND 4.0이다([`../LICENSE-ASSETS.md`](../LICENSE-ASSETS.md)). 오타나 오역도 그대로 두고, 1.12가
  읽지 못하는 부분은 코드에서 읽을 때 변환한다. 파일을 바꾸는 것은 형식 때문에 피할 수 없을 때뿐이다(`.json` → `.lang`, 블록 상태 형식,
  모델의 `block/` → `blocks/` 경로와 최상위 `parent`).
- **총기 팩의 형식을 지킨다.** 원작 팩이 그대로 읽혀야 하므로 필드 이름과 기본값을 바꾸지 않는다.
- **시험 코드는 `src/harness`에 둔다.** 본체에 시험용 속성, 로그, 분기를 넣지 않는다.
- **믹스인은 `src/main/java`에 두고 짧게 쓴다.** 판단은 일반 클래스에 맡긴다. 바닐라의 비공개 멤버는 리플렉션 대신 믹스인 accessor로 읽는다. 배포판에서는 이름이
  바뀌어 리플렉션이 실패한다.
- 새 클래스 이름 앞에 `Legacy`를 붙이지 않는다. 구분이 필요하면 `TACZ`를 쓴다.
- 코드 주석은 중국어, 문서와 빌드 설정과 스크립트는 한국어로 쓴다(지금까지의 관례).

## 빌드와 검사

```bash
./gradlew build                      # 유닛 테스트, 배포 검사, jar 만들기 (CI와 같음)
./gradlew test --tests "*이름*"      # 테스트 하나만
./gradlew runClient                  # 배포판과 같은 상태로 실행
./gradlew runServer
```

- 배포 jar는 `build/libs/TACZ-Legacy-<버전>.jar`이다. `-dev`와 `-sources`가 붙은 것은 개발용이다.
- `build`에는 배포 jar만 검사하는 두 작업이 들어 있다. `checkReleaseAccess`는 실제 게임에서 공개되지 않은 멤버를 쓰는지, `checkReleaseContents`는 시험용 코드가
  섞였는지 본다.
- 코드에서 쓰는 라이브러리(LuaJ, JOML, commons-math3, PlayerAnimator)는 이름을 `com.tacz.legacy.shadow`로 바꿔 jar에 넣는다. 다른 모드가 같은 라이브러리를 넣어도 충돌하지 않는다.
- 바닐라 1.12.2 소스는 `./gradlew setupDecompWorkspace` 뒤에 `build/rfg/minecraft-src/java`에서 볼 수 있다.
