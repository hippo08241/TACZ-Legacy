# TACZ-Legacy

`TACZ-Legacy`는 총기 모드 [Timeless and Classics Guns Zero (TACZ)](https://github.com/MCModderAnchor/TACZ)를 **Minecraft 1.12.2 Forge**로 옮긴 비공식 포트입니다.

- 원작 1.2.0-hotfix2와 똑같이 움직이는 것이 목표입니다. 일부러 다르게 둔 것은 [`docs/DIFFERENCES.md`](docs/DIFFERENCES.md)에 적어 두었습니다.
- 원작용 총기 팩을 고치지 않고 그대로 읽습니다. 원작의 기본 총기 팩(1.1.8, 총 70정)이 들어 있습니다.
- 버전은 0.1.0이고 아직 정식으로 배포하지 않았습니다. 남은 일과 확인하지 못한 것은 [`Todo.md`](Todo.md)에 있습니다.

---

## 설치

`mods` 폴더에 이 모드와 아래 필수 모드를 넣습니다. 서버와 클라이언트 모두 필요합니다.

| 실행 환경 | 필수 모드 |
|---|---|
| Forge `14.23.5.2847` 이상 (자바 8) | [Forgelin-Continuous](https://github.com/ChaosUnity/Forgelin-Continuous) 2.3.0.0 이상, [MixinBooter](https://github.com/CleanroomMC/MixinBooter) |
| [Cleanroom](https://github.com/CleanroomMC/Cleanroom) (자바 25) | Forgelin-Continuous 2.3.0.0 이상, [Fugue](https://github.com/CleanroomMC/Fugue), [Scalar](https://github.com/CleanroomMC/Scalar) |

- 확인한 버전은 [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md)에 있습니다.
- 총기 팩은 게임 폴더의 `tacz` 폴더에 zip 그대로, 또는 폴더로 풀어서 넣습니다. 게임 중에 넣었다면 `/tacz reload`로 다시 읽습니다.
  `/tacz packs`는 불러온 팩을, `/tacz issues`는 읽지 못한 파일과 이유를 보여 줍니다.
- 설정은 게임 안에서 Alt+T로 엽니다. 엎드리기(C)는 Aqua Acrobatics가 있어야 합니다.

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

## 1.12에 없는 제작 재료

원작 기본 팩의 제작법에는 구리, 네더라이트처럼 1.12에 없는 재료가 들어갑니다. 이런 재료는 `config/tacz/tacz-server.cfg`의
`MaterialSubstitutes`에 적힌 아이템으로 대신합니다. 게임 안의 설정 화면(서버 > recipe)에서도 바꿀 수 있습니다.

```
S:MaterialSubstitutes <
    minecraft:copper_ingot=minecraft:redstone_block
    minecraft:netherite_ingot=minecraft:skull@1
    minecraft:netherite_scrap=minecraft:diamond, minecraft:emerald
    #forge:plates/steel=ore:plateSteel, minecraft:iron_ingot
 >
```

- 한 줄에 하나씩 `재료=대체 아이템`으로 적습니다. 대체 아이템을 쉼표로 여러 개 적으면 어느 것이든 쓸 수 있습니다.
- 재료는 최신 버전의 아이템 ID나 `#`을 붙인 아이템 태그입니다. 대체 아이템은 1.12의 아이템 ID이고, `@메타데이터`(`@*`는 전부)를 붙이거나
  `ore:광물 사전 이름`으로 적을 수 있습니다.
- 백포트 모드 등으로 원본 아이템이 게임에 있으면 대체 아이템은 쓰지 않습니다.
- 파일을 고친 뒤에는 `/tacz reload`로 다시 읽습니다. 서버의 설정이 접속한 플레이어에게도 적용됩니다.

기본값에는 원작 기본 팩에 필요한 재료만 있습니다. 다른 총기 팩에 1.12에 없는 재료가 있으면 그 제작법은 만들 수 없고,
월드를 열거나 `/tacz reload`를 할 때 없는 재료가 로그에 경고로 나옵니다. 백포트 모드를 설치하거나, 위 설정에 대체 아이템을 추가하거나,
총기 팩의 제작법을 고치면 됩니다. 만들 수 없는 제작법은 `/tacz issues`로 모두 볼 수 있습니다.

## 명령어

`/tacz` 명령어는 관리자 권한(레벨 2)이 필요합니다. `[대상]`에는 플레이어 이름이나 `@a`, `@e` 같은 선택자를 쓰고, 생략하면 자신입니다.

| 명령어 | 하는 일 |
|---|---|
| `/tacz reload` | 총기 팩과 설정을 다시 읽음 |
| `/tacz packs`, `/tacz issues [네임스페이스] [쪽]` | 불러온 총기 팩, 읽지 못한 파일과 만들 수 없는 제작법 |
| `/tacz convert` | `config/tacz/custom`에 있는 옛 형식 총기 팩(zip)을 새 형식으로 바꿔 `tacz` 폴더에 넣음. 원래 파일은 그대로 둠 |
| `/tacz overwrite <true\|false>` | 게임을 시작할 때 기본 총기 팩을 원래대로 되돌릴지 |
| `/tacz config <항목> <true\|false>` | `defaultTableLimit`, `serverShootNetworkCheck`, `serverShootCooldownCheck` |
| `/tacz dummy [대상] <수>` | 든 총의 가상 예비 탄약 |
| `/tacz attachment_lock [대상] <true\|false>` | 든 총의 부착물을 바꾸지 못하게 잠금 |
| `/tacz hide_tooltip_part [대상] <숫자>` | 든 총의 툴팁에서 숨길 부분 |
| `/tacz debug <true\|false>` | 근접 공격 범위를 불꽃으로 표시 |
| `/tacz debug pegboard <수> <same\|different> [x y z]` | 총을 건 타공판을 한꺼번에 설치(그리기 성능 시험용) |

## 에드온

1.20.1용 에드온의 기능과 새로 만든 기능이 이 모드 안에 들어 있습니다. 설정 화면의 "에드온" 또는 `config/tacz/tacz-addons.cfg`에서 하나씩 켜고 끄고, 세부 설정을 바꿉니다.
서버에서는 게임 규칙에 영향을 주는 항목에 서버의 값이 적용됩니다.

| 에드온 | 기본값 | 내용 |
|---|---|---|
| 몹의 총 사용 | 켜짐 | 명령어 등으로 총을 쥐여 준 일반 몹이 그 총으로 공격 |
| NPC | 꺼짐 | 마을과 삼림 대저택에 총을 쓰는 사람이 나타남. `/tacz npc villagers`로 불러냄 |
| 탄약 상자 장신구 | 꺼짐 | 탄약 상자를 장신구 칸에 넣어 사용. Baubles 또는 BaublesEX 필요 |
| 총 내구도 | 꺼짐 | 총과 부착물이 닳고, 걸리고, 망가짐. 모루에서 수리 |
| 조준경 렌즈 확대 | 꺼짐 | 화면 전체 대신 렌즈 안만 확대. 조준하는 동안 FPS가 떨어짐 |
| 트윅 | 꺼짐 | 달리면서 사격 같은 조작, 모든 총의 수치 보정, 총알이 블록을 부수고 뚫는 규칙 |

자세한 내용과 원본 에드온과 다른 점은 [`docs/ADDONS.md`](docs/ADDONS.md)에 있습니다.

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
| Mohist / CatServer (서버) | 손에 든 총의 상태를 늦지 않게 보냄 |
| Scape and Run: Parasites | 기생충이 총에 적응하는 기준 선택, 여러 부위로 된 기생충을 총알 한 발에 한 번만 맞히기 (아래 설명) |
| 최신 버전 백포트 모드 | 구리, 자수정, 네더라이트 등 원본 아이템이 있으면 대체 재료 대신 사용 |
| CraftTweaker / GroovyScript | 제작대 제작법 수정 (위 설명) |
| Baubles / BaublesEX | 탄약 상자를 장신구 칸에 넣기 (에드온) |
| First Aid / Immersive Vehicles | 맞은 부위에 피해, 차체 모양대로 명중 (트윅 에드온) |
| GregTech CEu / Lumenized | 발광 효과 |

확인한 모드와 버전, 알려진 한계는 [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md)에 있습니다.

### 모드 호환 설정

다른 모드와 함께 쓸 때의 설정은 `config/tacz/tacz-compat.cfg`에 따로 있습니다. 게임 안의 설정 화면에서는 "모드 호환"입니다.
서버에서는 서버의 파일이 적용됩니다. 고친 뒤에는 `/tacz reload`로 다시 읽습니다.

| 항목 | 내용 |
|---|---|
| `AdaptationBasis` | Scape and Run: Parasites의 기생충이 무엇을 기준으로 총에 적응할지. `ammo`(탄약 종류마다, 기본값), `gun_type`(권총·소총 같은 분류마다), `gun`(총마다) |
| `TeleportDodgeEntityIds` | 엔더맨처럼 투사체를 무시하는 몹. 총알에 피해를 받게 함 |
| `PretendMeleeDamageEntityIds` | 총알을 쏜 사람의 직접 공격으로 받는 몹 |
| `VoidDamageEntityIds` | 무적과 불사의 토템을 무시하는 피해를 받는 몹 |
| `MultiPartHitOnce` | `MultiPartHitOnceEntityIds`의 몹은 히트박스가 여러 개여도 총알 한 발, 폭발 한 번, 근접 공격 한 번에 한 번만 맞힘. 피해는 처음 맞은 히트박스를 기준으로 하고, 나머지를 지나갈 때는 관통 수가 줄지 않음. 기본값 `true`. 다른 몹(엔더 드래곤 등)은 원작처럼 히트박스마다 맞음 |
| `MultiPartHitOnceEntityIds` | 위의 설정을 적용할 몹. `모드 ID:*`는 그 모드의 몹 전부. 기본값 `srparasites:*` |
| `LinkedPartEntityIds` | 마디 하나하나가 따로 된 몹이 이어져 한 마리인 경우(벌레 등). `엔티티 ID=앞 마디를 알려 주는 필드나 메서드 이름`. 기본값은 SRP 1.10.x의 벌레 5종 |

`TeleportDodgeEntityIds`, `PretendMeleeDamageEntityIds`, `VoidDamageEntityIds`는 예전에 `tacz-common.cfg`에 있었습니다. 적어 둔 값은 처음 실행할 때 새 파일로 자동으로 옮겨집니다.

3인칭 총 동작에 쓰는 PlayerAnimator는 필요한 부분이 이미 들어 있어 따로 설치하지 않아도 됩니다.
설정 화면의 렌더링 분류에서 "PlayerAnimator 3인칭 동작"(`tacz-client.cfg`의 `EnablePlayerAnimation`)을 끄면 PlayerAnimator를
설치하지 않은 원작과 같은 자세가 됩니다. 다른 플레이어 동작 모드와 충돌할 때도 끄세요.

---

## 개발

Gradle 실행에는 자바 17이 필요합니다. 컴파일에 쓰는 자바 8은 Gradle이 내려받습니다.

```bash
./gradlew setupDecompWorkspace   # 처음 한 번
./gradlew runClient              # 개발 클라이언트
./gradlew build                  # 테스트와 배포 jar (build/libs)
```

- Kotlin(Forgelin-Continuous), RetroFuturaGradle, Mixin(MixinBooter)을 씁니다.
- `gradle.properties`의 `use_mixins`, `use_coremod`, `use_access_transformer`를 바꿨다면 `setupDecompWorkspace`를 다시 실행하세요.
- 게임이 끝까지 켜지는지만 보려면 `bash scripts/runclient_smoke.sh`를 실행합니다. 사격, 재장전, 제작, 화면 캡처 같은 자동 시험은
  [`docs/TEST_HARNESS.md`](docs/TEST_HARNESS.md)를 보세요. 시험용 코드는 배포 파일에 들어가지 않습니다.
- 저장소 구조와 개발 규칙, 전체 문서 목록은 [`docs/README.md`](docs/README.md)에 있습니다.

---

## 라이선스

이 저장소는 [Timeless and Classics Guns Zero (TACZ)](https://github.com/MCModderAnchor/TACZ)를 1.12.2로 옮긴 비공식 포트이며, 원작의 에셋을 포함합니다.

- **코드**: [GNU GPL 3.0](LICENSE)
  - 원작 TACZ: `286799714`, `TartaricAcid`, `F1zeiL`, `xjqsh`, `ClumsyAlien`
  - 1.12.2 포트: [KasumiNova/TACZ-Legacy](https://github.com/KasumiNova/TACZ-Legacy), Hippo0824
  - Spigot 계열 서버에서 손에 든 총을 보내는 방식은 [Timeless and Classics Zero Legacy](https://github.com/Vendetta1871/Timeless-and-Classics-Zero-Legacy)(GPL 3.0)를 참고
- **에드온**
  - 탄약 상자 장신구: [Curios For Ammo Box](https://www.curseforge.com/minecraft/mc-mods/curios-for-ammo-box)를 옮김, GPL 3.0, 저작자 nanaios
  - 트윅: [TaCZ Tweaks](https://www.curseforge.com/minecraft/mc-mods/tacz-tweaks)를 옮김(무한 탄약 효과 그림 포함), GPL 3.0, Copyright (C) 2024-2025 MUKSC
  - NPC: [TACZ: NPCs](https://www.curseforge.com/minecraft/mc-mods/tacz-npcs)를 옮김(NPC 그림 포함), [MIT](LICENSE-TACZNPCS.txt), Copyright (c) 2024 Corrinedev
  - 총 내구도와 조준경 렌즈 확대: [TACZ: Durability](https://www.curseforge.com/minecraft/mc-mods/tacz-durability)와
    [TaCZ Realistic Scopes Overhaul classic](https://www.curseforge.com/minecraft/mc-mods/tacz-realistic-scopes-overhaul-slassic)의 동작을 참고해 새로 작성. 코드와 그림은 가져오지 않음
- **에셋**: [CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/deed.ko), 저작자 TACZ Dev Team (아트: `NekoCrane`, `Receke`, `Pos_2333`)
  - 비영리로만 쓸 수 있고, 고친 에셋은 배포할 수 없습니다. 자세한 내용은 [LICENSE-ASSETS.md](LICENSE-ASSETS.md)를 보세요.
- **내장 라이브러리**: [PlayerAnimator](https://github.com/KosmX/minecraftPlayerAnimator)의 anim-core, [MIT](LICENSE-PLAYERANIMATOR.txt), 저작자 KosmX
