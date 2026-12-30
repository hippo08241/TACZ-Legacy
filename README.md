# TACZ-Legacy

`TACZ-Legacy`는 `TACZ`의 **Minecraft 1.12.2 Forge 포팅 프로젝트**이며, **Kotlin + RetroFuturaGradle** 기술 스택을 사용합니다.

프로젝트 목표:

- TACZ의 핵심 게임플레이, 상호작용, 기능을 이식하고 일관성을 유지
- 기존 아트 리소스와 리소스 명명 체계를 최대한 재사용
- 1.20 시대의 "모드 데이터팩 / 총기 팩(건팩)"을 가능한 한 매끄럽게 이식하고 호환성을 유지
- 1.12.2 렌더링 측 아키텍처를 재구성하여 확장 가능한 렌더링 파이프라인 제공

---

## 현재 단계

현재 저장소에서 완료된 항목:

- Kotlin 1.12.2 프로젝트 기본 설정 초기화
- 모드 메인 엔트리 / 프록시 골격 구축
- Mixin 기본 환경 초기화(`mixins.tacz.json`)
- 프로젝트 수준 Copilot 가이드 파일 초기화(`.github/copilot-instructions.md`)
- 마이그레이션 청사진 문서 초기화(`docs/MIGRATION_PLAN.md`)

---

## 기술 스택

- Minecraft Forge `1.12.2`(`14.23.5.2847`)
- Kotlin(Forgelin-Continuous)
- RetroFuturaGradle
- Sponge Mixin(MixinBooter를 통해 연동)

---

## 빠른 시작

1. 디컴파일 작업 공간 초기화: `gradlew setupDecompWorkspace`
2. Gradle 프로젝트 가져오기/새로고침(IDEA)
3. 개발 환경 실행: `gradlew runClient` / `gradlew runServer`

> `gradle.properties`의 `use_mixins/use_coremod/use_access_transformer` 등의 스위치를 변경했다면, setup을 다시 실행하고 Gradle을 새로고침하는 것을 권장합니다.

### 자동화 스모크 테스트

- 순수 컴파일 검사: `./gradlew classes`
- 클라이언트 로딩 스모크 테스트: `bash scripts/runclient_smoke.sh`
- 사용자 지정 타임아웃(초): `bash scripts/runclient_smoke.sh 120`

이 스크립트는 로그를 `build/smoke-tests/`에 출력하며, 다음 조건 중 하나를 만족하면 통과로 판정합니다:

- 타임아웃 전에 `FoundationSmoke` + `Forge Mod Loader has successfully loaded` 시작 완료 마커에 도달
- 마커에 도달하면 스크립트가 자동으로 클라이언트를 종료하고 반환하므로, 콘솔이 계속 멈춰 있지 않습니다

이는 "실제 MC 환경까지 정상적으로 시작되는지"에 대한 회귀 검증에 적합합니다. 사격, 재장전, 제작, 화면 캡처 같은 자동 시험은 별도의 시험용 모드에 들어 있습니다. 사용법은 [`docs/TEST_HARNESS.md`](docs/TEST_HARNESS.md)를 참고하세요. 시험용 모드는 배포 파일에 포함되지 않습니다.

---

## 스크립트로 제작대 레시피 수정 (CraftTweaker / GroovyScript)

CraftTweaker가 설치되어 있으면 `mods.tacz.GunSmithTable`로 총기 제작대 레시피를 추가하거나 제거할 수 있습니다.
스크립트는 서버와 클라이언트 양쪽에 같은 내용으로 있어야 합니다(CraftTweaker의 일반적인 규칙).

```zenscript
import mods.tacz.GunSmithTable;

// 추가: ID, 결과물, 재료(개수는 재료에 * 로 지정), [분류], [제작대]
GunSmithTable.addRecipe("mypack:gun/cheap_m4a1", GunSmithTable.gun("tacz:m4a1"), [<minecraft:iron_ingot> * 4, <ore:plankWood>]);
GunSmithTable.addRecipe("mypack:ammo/bulk_9mm", GunSmithTable.ammo("tacz:9mm", 60), [<minecraft:gunpowder> * 2], "tacz:ammo", "tacz:ammo_workbench");

// 제거
GunSmithTable.removeRecipe("tacz:gun/aa12");                 // 레시피 ID로
GunSmithTable.removeByOutput(GunSmithTable.gun("tacz:ak47")); // 결과물로
GunSmithTable.removeAll();                                     // 총기 팩 레시피 전부
```

- `GunSmithTable.gun(id)`, `ammo(id, 개수)`, `attachment(id)`로 TACZ 아이템을 만들 수 있습니다.
- 분류를 생략하면 결과물 종류에 따라 자동으로 정해집니다(총기는 총기 종류, 탄약은 `tacz:ammo`).
- 제작대를 생략하면 그 분류 탭이 있는 모든 제작대에 표시됩니다. 스크립트 레시피는 총기 팩의 레시피 필터에 영향을 받지 않습니다.

GroovyScript에서는 `mods.tacz.gun_smith_table`로 같은 기능을 쓸 수 있으며, `/gs reload`도 지원합니다.

```groovy
def table = mods.tacz.gun_smith_table
table.addRecipe('mypack:gun/cheap_m4a1', table.gun('tacz:m4a1'), [item('minecraft:iron_ingot') * 4, ore('plankWood')])
table.addRecipe('mypack:ammo/bulk_9mm', table.ammo('tacz:9mm', 60), [item('minecraft:gunpowder') * 2], 'tacz:ammo', 'tacz:ammo_workbench')
table.removeRecipe('tacz:gun/aa12')
table.removeByOutput(table.gun('tacz:ak47'))   // 아이템으로 제거할 때는 NBT(총기 ID)까지 비교
table.removeAll()
```

## 함께 쓰는 모드 (모두 선택)

| 모드 | 연동 내용 |
|---|---|
| JEI / HEI | 제작대 제작법, 총·부착물·탄약 조회 페이지 |
| OptiFine / Demonica | 셰이더팩을 써도 스코프 투시, 렌즈 효과, 열화상이 나옴 |
| Aqua Acrobatics | 엎드리기 |
| Controllable 0.11.x | 컨트롤러로 총 조작, 사격 진동 |
| Shoulder Surfing Reloaded 2.9.x | 어깨 시점에서 조준점 표시 |
| Carry On | TACZ 블록을 들어 옮기지 못하게 함 |
| Mouse Tweaks (정식, Unofficial) | 탄약통 오른쪽 클릭이 겹쳐 처리되지 않게 함 |
| Better Combat Rebirth / Immersive Combat | 총을 들면 근접 공격 대신 사격과 조준이 되게 함 |
| Worse Hurt Timer | 연사와 산탄의 피해가 사라지지 않게 함 |
| 최신 버전 백포트 모드 | 구리, 자수정, 네더라이트 등 원본 아이템이 있으면 제작 재료로 사용 |
| CraftTweaker / GroovyScript | 제작대 제작법 수정 (위 설명) |
| GregTech CEu / Lumenized | 발광 효과 |

확인한 모드와 버전, 알려진 한계는 [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md)에 있습니다.

3인칭 총 동작에 쓰는 PlayerAnimator는 필요한 부분이 이미 들어 있어 따로 설치하지 않아도 됩니다.
설정 화면의 렌더링 분류에서 "PlayerAnimator 3인칭 동작"(`tacz-client.cfg`의 `EnablePlayerAnimation`)을 끄면 PlayerAnimator를
설치하지 않은 원작과 같은 자세가 됩니다. 다른 플레이어 동작 모드와 충돌할 때도 끄세요.

---

## 문서 안내

- 프로젝트 개요: `PROJECT_OVERVIEW.md`
- 마이그레이션 청사진: `docs/MIGRATION_PLAN.md`
- 아키텍처 및 렌더링 청사진: `docs/ARCHITECTURE_BOUNDARY_AND_RENDER_PIPELINE.md`
- Copilot 협업 가이드: `.github/copilot-instructions.md`

---

## 설계 원칙(마이그레이션 기간)

1. **호환성 우선**: 먼저 동작과 데이터 호환성을 보장한 뒤 구조를 개선합니다.
2. **계층별 마이그레이션**: 리소스/데이터 계층, 로직 계층, 렌더링 계층을 단계적으로 진행합니다.
3. **관측 가능성**: 핵심 시스템은 마이그레이션 기간 동안 반드시 로그와 진단 스위치를 갖춰야 합니다.
4. **롤백 가능**: 위험도가 높은 변경(특히 렌더링)은 점진적 적용 스위치를 지원해야 합니다.
5. **분리하되 MC와 단절하지 않기**: 단위 테스트를 위해 핵심 로직은 가능한 한 MC 의존성을 제거하되, 명확한 MC 어댑터 계층은 유지합니다.

---

## 라이선스

이 저장소는 [Timeless and Classics Guns Zero (TACZ)](https://github.com/MCModderAnchor/TACZ)를 1.12.2로 옮긴 비공식 포트이며, 원작의 에셋을 포함합니다.

- **코드**: [GNU GPL 3.0](LICENSE)
  - 원작 TACZ: `286799714`, `TartaricAcid`, `F1zeiL`, `xjqsh`, `ClumsyAlien`
  - 1.12.2 포트: [KasumiNova/TACZ-Legacy](https://github.com/KasumiNova/TACZ-Legacy), Hippo0824
- **에셋**: [CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/deed.ko), 저작자 TACZ Dev Team (아트: `NekoCrane`, `Receke`, `Pos_2333`)
  - 비영리로만 쓸 수 있고, 고친 에셋은 배포할 수 없습니다. 자세한 내용은 [LICENSE-ASSETS.md](LICENSE-ASSETS.md)를 보세요.
- **내장 라이브러리**: [PlayerAnimator](https://github.com/KosmX/minecraftPlayerAnimator)의 anim-core, [MIT](LICENSE-PLAYERANIMATOR.txt), 저작자 KosmX
