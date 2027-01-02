# 다른 모드와의 호환성

배포 jar를 실제 포지 1.12.2-14.23.5.2860(자바 8) 또는 Cleanroom(자바 25) 클라이언트에서 다른 모드와 함께 실행해 확인한 기록이다.
**다른 모드의 파일은 고치지 않는다.** TACZ 쪽에서 할 수 있는 처리만 한다. 다른 모드 사이의 문제와 상대 모드의 사전(oreDict) 누락은 고치지 않는다.

마지막 확인: 2027-01-01(SRP, 에드온), 나머지는 2026-12-31. 공통 환경은 Forgelin-Continuous 2.3.0.0, MixinBooter 12.8이다.
2026-12-30에 총 모델 그리기를 디스플레이 리스트로 바꾸면서 VintageHorizons를 뺀 렌더링 모드 전부(셰이더 포함)와 아래의 "한꺼번에 설치한 상태"를 다시 확인했다.

## 확인한 버전

"맞춤 처리"가 있는 모드는 갱신될 때마다 다시 확인해야 한다. "없음"인 모드는 따로 넣은 코드가 없다.

### 렌더링

| 모드 | 확인한 버전 | 결과 | 맞춤 처리 |
|---|---|---|---|
| Celeritas | 2.6.0-autobuild.be19e824 | 정상 | 없음 |
| OptiFine | HD_U_G6_pre1, 셰이더 없음 / BSL 10.1.10 / MakeUp UltraFast 9.6c | 정상 | `integration/shaderpack` |
| Demonica | 0.9.1(소스 빌드, S8TNLib 0.4.0-SNAPSHOT, Celeritas 2.5.0 d94ec1e5 포함), 셰이더 없음 / MakeUp 9.6c. Cleanroom 0.7.21-alpha | 정상 | `integration/shaderpack` |
| Nothirium + Naughthirium | 0.4.9-beta + 3.0.0 (RenderLib 1.4.5) | 정상 | 없음 |
| VintageHorizons | 1.2.4(소스 빌드), Cleanroom 0.6.13-alpha | 정상 | 없음 |
| Lumenized | 1.0.4 (CTM 1.0.2.31, CodeChickenLib 3.2.3.358) | 정상 | `integration/lumenized` |
| Lumenized + Celeritas | 위 버전 | 정상 | `LumenizedTextureUnits` |
| CrankShaft | 1.2.0, Cleanroom 0.7.21-alpha | 정상 | `client/util/SceneFramebuffer` |

- Demonica, CrankShaft는 자바 25용 Cleanroom 모드라 포지에서는 실행되지 않는다. VintageHorizons는 GLFW를 쓰는 Cleanroom 0.6 이하용이고,
  SDL로 바뀐 0.7에서는 TACZ와 상관없이 월드에 들어갈 때 튕긴다.

### 제작법 보기와 조작

| 모드 | 확인한 버전 | 결과 | 맞춤 처리 |
|---|---|---|---|
| JEI | 4.24.0.1043 | 정상 | `integration/jei` |
| Had Enough Items | 4.39.1 | 정상 | `integration/jei` |
| Mouse Tweaks | 2.10, 2.10.1 | 정상 | `mixin/compat/mousetweaks` |
| Mouse Tweaks Unofficial | 3.1.5, 3.2.1 | 정상 | `mixin/compat/mousetweaks` |

### 최적화

| 모드 | 확인한 버전 | 결과 | 맞춤 처리 |
|---|---|---|---|
| VintageFix | 0.7.2 | 정상 | 없음 |
| Chibi | 5.34 | 정상 | 없음 |
| Alfheim | 1.7 (Red Core 0.7.1) | 정상 | 없음 |
| StellarCore | 1.6.14 (ConfigAnytime 3.0) | 정상 | 없음 |

### 전투와 기타

| 모드 | 확인한 버전 | 결과 | 맞춤 처리 |
|---|---|---|---|
| Worse Hurt Timer | 1.5.0.3 | 정상 | `integration/hurttimer` |
| Better Hurt Timer | 1.5.0.6 | 정상 | 없음 |
| Better Combat Rebirth | 1.5.6 | 정상 | `mixin/compat/bettercombat` |
| Immersive Combat | 12-13-25 | 정상 | `mixin/compat/bettercombat` |
| Fluidlogged API | 3.3.3 | 정상 | 없음 |
| Friendly Chests | 2.0.1 | 정상 | 없음 |
| Universal Tweaks | 1.21.0 | 정상 | 없음 |
| Sound Physics Remixin | 1.3.2-beta | 정상 (아래 "알려진 한계") | 없음 |
| Thermal Expansion | 5.5.7.1 (CoFH Core 4.6.6.1, CoFH World 1.4.0.1, Redstone Flux 2.1.1.1, Thermal Foundation 2.6.7.1) | 정상. 백포트 전부와 함께 넣어도 정상 | 없음 |
| Dynamic Trees + Dynamic Trees Backports | 0.9.29 + 1.3.1 | 정상 | 없음 |
| Scape and Run: Parasites | **1.9.21**(1.9.x 기준), **1.10.9**(1.10.x 기준), 1.9.11, 1.10.0, 1.10.10 | 정상 (아래 "기생충의 적응", "여러 부위로 된 몹") | `integration/srparasites`, 호환 설정 `LinkedPartEntityIds` |

### 에드온

에드온([`ADDONS.md`](ADDONS.md))을 켰을 때만 쓰는 처리다.

| 모드 | 확인한 버전 | 에드온 | 결과 | 맞춤 처리 |
|---|---|---|---|---|
| Baubles | 1.5.2 | 탄약 상자 장신구 | 정상 | `addon/ammobox/BaublesBridge` |
| BaublesEX | 2.3.7 | 탄약 상자 장신구 | 정상. 전용 칸은 게임을 다시 시작해야 생김 | `addon/ammobox/BaublesExBridge` |
| Had Enough Items | 4.39.1 | 총 내구도(모루 수리 표시) | 정상 | `integration/jei` |
| First Aid | 1.6.22 | 트윅 | 정상. 발, 다리, 몸통, 머리를 쏘면 그 부위가 다침 | `addon/tweaks/FirstAidCompat` |
| Immersive Vehicles | 25.0.0 (공식 콘텐츠 팩 V30) | 트윅 | 정상. 차에 쏜 광선 400개의 결과가 차체 모양과 모두 같음(처리 전 113개) | `BulletHitboxHelper` |
| Celeritas | 2.6.0-autobuild.be19e824 | 조준경 렌즈 확대 | 정상 | `integration/terrain` |
| Nothirium + Naughthirium | 0.4.9-beta + 3.0.0 (RenderLib 1.4.5) | 조준경 렌즈 확대 | 정상 | `integration/terrain` |
| OptiFine | HD_U_G6_pre1 | 조준경 렌즈 확대 | 셰이더 없이 정상. 셰이더팩을 쓰면 원작처럼 화면 전체를 확대 | 없음 |

- Demonica에서는 조준경 렌즈 확대를 확인하지 않았다.
- 에드온을 모두 켜고 아래의 "한꺼번에 설치한 상태"에 BaublesEX를 더한 것과, OptiFine·HEI·First Aid를 함께 넣은 것도 자동 점검을 통과했다.

### 한꺼번에 설치한 상태

Celeritas, Lumenized, JEI, Mouse Tweaks, VintageFix, StellarCore, Alfheim, Universal Tweaks, Fluidlogged API, Friendly Chests, Sound Physics Remixin,
Better Combat Rebirth, Worse Hurt Timer를 **한꺼번에 설치한 상태**도 같은 장면으로 확인했다.

### 서버

| 서버 | 확인한 버전 | 결과 | 맞춤 처리 |
|---|---|---|---|
| Mohist | 1.12.2 build 389 (Forge 14.23.5.2864) | 정상. 볼트액션 연사, 아래 총기 팩의 제작법, 에드온을 모두 켠 상태 | `integration/hybridserver` |

CatServer 같은 다른 Forge + Spigot 서버에서도 같은 처리가 켜지지만 실행해 보지는 않았다.

### 총기 팩 (1.20.1용, 고치지 않은 zip)

모든 총을 한 번씩 들어 보고, 순정 포지 서버와 Mohist에서 제작법을 전부 실제 재료로 만들어 보았다. 팩은 이 저장소에 넣지 않는다.
"기본 설정"은 백포트 모드가 없을 때 만들 수 있는 수이고, 나머지는 1.12에 없는 재료가 필요하다. 백포트 모드 9개를 넣거나(아래 표의 처음 세 줄)
`MaterialSubstitutes`에 없는 재료 10가지를 적으면 "전체"만큼 만들 수 있다.

| 팩 | 확인한 버전 | 제작대 제작법 (기본 설정 / 전체) | 작업대 제작법 (기본 설정 / 전체) |
|---|---|---|---|
| Applied Armorer (Koei) | 1.1.4.1 | 64 / 66 (다른 하나는 결과물이 팩에 없음) | 1 / 1 |
| Create Armorer (Koei) | 1.2.0.2 | 33 / 36 | 0 / 1 |
| Cyber Armorer (Koei) | 1.1.5 | 66 / 68 | 5 / 5 |
| EMX Arms | CurseForge 파일 6519193 | 99 / 113 | 1 / 2 |
| PGP Perseus | CurseForge 파일 7352659 | 71 / 76 | 6 / 6 |
| TRIS-dyna | 1.1.5 | 40 / 46 | 1 / 1 |

### 백포트 (대체 재료 대신 원본 아이템 사용)

기본 팩에 나오는 재료 가운데 1.12에 없는 것은 평소 다른 아이템으로 대신한다(구리 → 레드스톤 블록, 네더라이트 → 위더 스켈레톤 머리, 자수정 → 네더 석영,
버섯불 → 바다 랜턴, 우는 흑요석 → 흑요석. 서버 설정 `MaterialSubstitutes`). 아래 모드가 원본 아이템을 추가하면 그 아이템을 쓰고, 실제로 제작되는 것까지 확인했다.
처리는 `ModernMaterials` 한 곳에 있다. 광물 사전에 이름이 있으면 그 이름으로, 없으면 아이템 ID로 찾는다.

| 모드 | 확인한 버전 |
|---|---|
| Backport Core / Buzzy Bees / Nether Update | 1.9.4, 1.9.6 / 1.4.3 / 1.5.2 |
| Caves & Cliffs / Village & Pillage / Update Aquatic (Backport) | 1.5.4 / 2.11.2 / 1.6.3, 1.6.4 |
| Wild Update / Trails & Tales / Tricky Trials (Backport) | 1.4.4 / 1.3.1 / 1.4.3 |
| Game Drops (Backport) | 1.3.0 |
| Unseen's Nether Backport | 0.9 (Nether API 1.5.4) |
| Caves and Cliffs | 1.0.9 |
| Farmer's Future Delight | 1.8.5 |
| Netherite Backport | 1.0.0 |
| Future MC / Future Versions | 0.2.21 / 1.3.1 |
| Backported Stuff, Deep Retrograde | 1.0.1, 1.1.0 (필요한 재료가 들어 있지 않아 대체 재료를 씀) |

2027-01-02에 위 표의 처음 네 줄(10개 모드)을 Thermal Expansion, Dynamic Trees와 함께 넣고 다시 확인했다.
2026-12-31에 처음 세 줄(9개 모드)을 함께 넣고 확인했다. 재료가 없다는 경고가 나오지 않고, 기본 팩과 위 총기 팩의 제작법을 전부 만들 수 있다.

### 기생충의 적응 (Scape and Run: Parasites)

호환 설정 `AdaptationBasis`로 기생충이 총에 적응하는 기준을 고른다. 총알과 그 총알의 폭발에 적용한다. 총으로 때리는 근접 공격과 다른 무기, 다른 몹이 쏜 총은 SRP의 기준 그대로다.

| 값 | 따로 적응하는 것 |
|---|---|
| `ammo` (기본값) | 탄약 종류. 글록과 MP5는 둘 다 9mm라서 함께 쌓인다 |
| `gun_type` | 총의 분류(권총, 기관단총, 소총, 저격총 등). 팩의 총 목록에 적힌 `type` |
| `gun` | 총 하나하나(AK-47, M4A1 등). 같은 총을 여러 자루 가져도 같은 총이다 |

- **SRP의 기준이 버전마다 다르다.** 1.9.11~1.10.9는 플레이어가 쏘면 손에 든 아이템의 ID로 적응을 쌓는다. 총은 모두 같은 아이템(`tacz:modern_kinetic_gun`)이라
  처리하지 않으면 총 하나에 적응한 기생충이 모든 총에 적응한다. 1.10.10은 총알에 피해 이름을 쓴다.
- **처리 방법**: SRP가 공개한 적응 목록(`getResistanceS`, `getResistanceI`)에서, 피해를 주는 동안만 우리 이름의 칸을 SRP가 찾을 이름으로 보여 주고 곧바로 되돌린다. SRP의
  파일은 고치지 않는다. 죽은 기생충이 군집에 적응을 넘기기 전에 이름을 되돌린다.
- **한 마리가 배울 수 있는 가짓수는 SRP의 설정을 따른다**(1.9.21과 1.10.9의 기본값: 원시 5, 적응 8, 순수 12). `gun`으로 두고 총을 많이 바꿔 쓰면 가짓수가 다 차서 그 뒤의 총에는 적응하지
  않는다.
- 1.10.x의 "세대" 기능이 켜져 있으면 초기 세대는 어떤 피해에도 적응하지 않는다. 적응 단계 기생충의 촉수를 부수면 적응이 초기화된다. 둘 다 SRP의 규칙이다.
- 총에 아예 적응하지 않게 하려면 SRP 설정의 `Damage Types BlackList Items`에 `tacz:modern_kinetic_gun`을, `Damage Types BlackList Else`에 `tacz_bullet`을 적는다. 어느 쪽을 보는지는
  SRP의 버전과 총알·폭발에 따라 다르므로 둘 다 적는다.
- **1.9.1은 지원하지 않는다.** 원래 피해 이름으로 적응해서 총알은 연동 없이도 설정대로 나뉘지만, 가짓수가 한도에 닿으면 이미 배운 것도 더 늘지 않는 규칙이라 칸을 잠시 더 보여 주는 위의
  방법이 적응을 막는다. 그래서 연동을 끄며, 로그에 지원하지 않는 버전이라고 한 번 나온다. 폭발은 SRP의 기준대로 쌓인다.

### 여러 부위로 된 몹

호환 설정 `MultiPartHitOnce`(기본값 켜짐)는 `MultiPartHitOnceEntityIds`의 몹(기본값 `srparasites:*`, SRP의 모든 몹)을 총알 한 발, 폭발 한 번, 근접 공격 한 번에 한 번만 맞힌다.
목록에 없는 몹은 엔더 드래곤을 포함해 원작처럼 부위마다 맞고 관통 수도 부위마다 준다. 한 번만 맞는 몹의 피해는 처음 맞은 부위로 계산하고, 나머지 부위는
관통 수를 쓰지 않고 지나가 뒤에 있는 대상을 맞힌다. 부위마다 정해진 약점 배율(SRP의 비콘 머리 3배 등)은 그 모드의 것을 그대로 쓴다.

몹이 부위를 만드는 방법은 세 가지이고, 앞의 두 가지는 어느 것이 본체인지 자동으로 알아본다.

| 방법 | 예 | 처리 |
|---|---|---|
| 1.12의 `MultiPartEntityPart` | 엔더 드래곤, SRP 1.10.x의 `EntityHitbox`(거미, 리커, 엔더맨 등) | 자동 |
| 본체를 `parent` 필드로 가리키는 별도 엔티티 | SRP의 `EntityBody`(4단계 비콘·디스패처, 오버로드, 적응 단계 기생충 등) | 자동 |
| 마디마다 체력이 따로 있는 생물이 이어짐 | SRP 1.10.x의 벌레: `pri_tozoon`, `pri_burrower`, `ada_tozoon`, `ada_burrower`, `carrier_worm` | `LinkedPartEntityIds`에 적힌 것만 |

- **확인한 방법**: 부위가 있는 SRP 몹 전부(1.9.21에서 16종, 1.10.9에서 33종)를 부위를 가장 많이 지나는 방향으로 쏘아 피해 횟수, 남은 관통 수, 뒤에 세운 대상이 맞는지를
  보았다. 모두 한 번만 맞고 관통 수를 1만 썼다.
- **벌레의 마디**: 맞은 마디만 피해를 받는다. 그 피해의 절반을 앞 마디에 차례로 넘기는 것은 SRP의 규칙이라 그대로 둔다.
- **떨어져 나온 부위**: SRP는 부위의 체력이 다하면 그 자리에 덩굴(`EntityTendril`)을 새 몹으로 만든다. 부위를 떼어 낸 그 총알은 새로 생긴 덩굴을 맞히지 않는다.
- **다른 모드의 몹 추가하기**: `MultiPartHitOnceEntityIds`에 `모드 ID:*`나 엔티티 ID를 적는다. 마디가 이어진 몹은 거기에 더해 `엔티티 ID=이름` 형식으로 `LinkedPartEntityIds`에 적는다. 이름은 앞 마디를 알려 주는 필드나 인수 없는 메서드이고, 엔티티, UUID,
  엔티티 번호 가운데 하나를 돌려주어야 한다. 그런 것이 없으면 로그에 한 번 적고 넘어간다.

## 무엇이 문제였고 어떻게 처리했나

- **OptiFine 셰이더팩**: 스코프를 달면 화면이 검게 덮였다. 셰이더팩 버퍼에는 투시 구멍을 표시할 스텐실이 없다. 화면을 지운 직후 깊이 텍스처를
  깊이+스텐실로 바꾼다(`ShaderPackStencil`, 원작이 Oculus에서 하는 방식). 렌즈 효과는 원작처럼 셰이더 합성이 끝난 뒤 그린다(`DeferredScopeLens`).
- **Demonica 셰이더팩**: 스텐실은 이미 있다. 셰이더팩 사용 여부와 그림자 단계를 Iris 공개 API로 읽어 같은 처리를 쓴다(`IrisShaders`).
- **CrankShaft**: 본 화면의 깊이를 렌더버퍼 대신 텍스처로 바꾼다. 렌즈 가장자리 음영이 사라지고 열화상이 벽 너머를 비췄다. 실제로 붙어 있는
  깊이를 조회해 쓴다(`SceneFramebuffer.Depth`).
- **Lumenized + Celeritas**: 엔티티와 총, 제작대가 모두 사라졌다. TACZ의 발광 효과를 모두 꺼도 똑같이 생기는 두 모드 사이의 문제다. Lumenized가 켜 둔 텍스처 유닛에
  Celeritas의 텍스처가 묶여 투명도가 0에 가까워진다. 월드를 다 그린 뒤 그 유닛을 끈다.
- **JEI**: 창이 작으면 아이템 목록이 제작대 오른쪽을 덮었다. 제작대와 총기 팩 탭이 차지한 자리를 알려 준다(`JeiGuiAreas`).
- **Mouse Tweaks**: 탄약통을 든 오른쪽 클릭이 먹지 않았다. 탄약통을 들고 있는 동안에는 바닐라 클릭으로 처리하게 한다.
- **Worse Hurt Timer**: 공격자마다 무적시간을 따로 두어 연사와 산탄 피해가 거의 사라졌다(미니건 320 → 16). TACZ 총알 피해를 그 모드의 예외 목록에 넣는다.
- **Mohist, CatServer 등 Forge + Spigot 서버**: 볼트액션 총의 노리쇠를 늦게 당기고, 한 발로 총성이 두 번 났다. 이런 서버는 NBT만 바뀐 아이템을 20틱마다
  한 번만 비교해서 약실이 비었다는 상태가 최대 1초 늦게 도착한다(Spigot 설정 `item-dirty-ticks`). 손에 든 총이 바뀌면 같은 틱에 보낸다(`HybridServerCompat`).
- **Thermal Expansion + 백포트**: 게임을 켜는 중에 튕겼다. Thermal Expansion은 제재소 제작법을 만들려고 원목마다 맞는 제작법을 처음부터 찾는데, 아직 월드가 없어 `null`을 넘긴다.
  Village & Pillage Backport의 `future_mc_*_wood` 6종은 `logWood`에 있지만 판자 제작법이 없어서 끝까지 찾다가 TACZ의 제작법에 닿았다. 코틀린은 `null`이 아닌 것으로 적은 매개변수를
  쓰지 않아도 검사하므로 여기서 오류가 났다. TACZ의 제작법이 월드 없이도 답하게 했고, 같은 일이 다른 메서드에서 생기지 않게 본체를 그 검사 없이 컴파일한다
  (`build.gradle.kts`의 `-Xno-param-assertions`).
- **Better Combat Rebirth**: 가까운 적에게 총이 나가지 않고 주먹질을 했고, 조준할 때 왼손 무기로 공격했으며, 총 조준점 위에 십자선이 겹쳤다.
- **Immersive Combat**: 총을 쏘면서 주먹질도 같이 했고, 조준할 때 왼손 무기로 두 번 공격했다. 두 모드 모두 총을 들고 있으면 클릭을 넘기게 한다.

## 알려진 한계

- **Sound Physics Remixin**: 총소리에는 울림과 차폐가 적용되지 않는다. 이 모드는 거리 감쇠가 없는 소리를 건너뛰는데, TACZ는 원작처럼 거리에 따른 음량을
  직접 계산하고 감쇠 없이 재생한다. 소리는 원래대로 들린다.
- **셰이더팩의 렌더 해상도**를 100%가 아닌 값으로 바꾸면 렌즈 효과만 빠진다(원작과 같음). 투시와 조준망은 나온다.
- 셰이더팩이 실수(float) 깊이를 쓰면 투시 구멍 없이 그린다. 확인한 셰이더팩은 모두 해당하지 않는다.
- Demonica에서 BSL은 시험 컴퓨터(그래픽 카드 없음)에서 너무 느려 끝까지 확인하지 못했다.
- 그래픽 카드가 없는 환경(Mesa llvmpipe)에서 확인했다. 그래픽 드라이버마다 다른 문제는 볼 수 없다.
- 소리는 가상 장치로 재생해 오류가 없는지만 확인했다. 실제로 들어 보지는 못했다.

## 코드 배치 규칙

| 위치 | 내용 |
|---|---|
| `integration/<모드>/` | 그 모드와 관련된 코드 전부. 다른 코드는 이 폴더의 진입점 하나만 부른다. 모드가 없을 때 그 모드의 클래스를 읽지 않게 확인(`Compat`)과 실제 호출(`Bridge`)을 나눈다 |
| `mixin/compat/<모드>/` + `mixins.tacz.<이름>.json` | 상대 모드 안에 끼워 넣는 처리. `LateMixinLoader`에 모드 ID를 적으면 그 모드가 있을 때만 읽는다. 설정은 `"required": false`, 클래스는 `@Pseudo`여야 상대가 바뀌어도 게임이 튕기지 않는다(`OptionalMixinConfigTest`가 확인) |
| 그 밖 | 특정 모드를 언급하지 않는 일반 처리만. 예: "지금 묶여 있는 버퍼 기준으로 그린다" |

- 상대 모드의 판이 맞지 않으면 그 연동만 끄고 경고를 한 번 남긴다(`OptionalIntegration`).
- 순서: ① 특정 모드와 무관한 일반 처리 → ② 상대가 공개한 API나 설정 → ③ 이벤트 → ④ 믹스인. 뒤로 갈수록 상대의 갱신에 약하다.
- 처리 코드가 이 폴더들만으로 감당하기 어려워지면 `integration`과 `mixin/compat`를 별도 모드로 떼어낼 수 있다. 지금은 규모가 작아 나누지 않았다.
- 배포 jar에서만 나는 오류가 있다. 개발 환경은 다른 모드의 접근 변환기 때문에 비공개 멤버가 공개로 보인다. `./gradlew check`의 `checkReleaseAccess`가
  실제 공개 여부와 비교한다.

## 다시 확인하는 방법

`scripts/compat/run_client.sh`가 진짜 클라이언트를 내려받아 배포 jar, 시험용 모드(`build/harness`, [`TEST_HARNESS.md`](TEST_HARNESS.md)), 지정한 모드를
함께 실행한다(리눅스, Xvfb 필요. `combat`은 xdotool도 필요). 배포 jar에는 시험 코드가 없으므로 시험용 모드를 빼면 아무 일도 일어나지 않는다.

```bash
./gradlew build   # build/libs에 배포 jar, build/harness에 시험용 모드
# 동작 확인: 탄약통·보관함 클릭, 제작 재료, 연사·산탄 피해, 실제 마우스로 사격과 근접
CHECKS=mouse,materials,hurt,combat scripts/compat/run_client.sh 이름 Forgelin-Continuous.jar mixinbooter.jar 대상모드.jar
# 화면 캡처: run/compat/shots/이름/
SCENES='world_.*|aim_.*|refit_.*|pa_.*|jei_.*' scripts/compat/run_client.sh 이름 Forgelin-Continuous.jar mixinbooter.jar 대상모드.jar
```

- 대상 모드를 뺀 실행을 먼저 해 두고 로그와 그림을 비교한다. 월드는 매번 새로 만들어 배경(마을, 동물)은 달라진다.
- `aim_*_riser`처럼 시험용 총기 팩이 필요한 장면은 팩이 없으면 부착물이 빠진 채 찍힌다.
- Cleanroom은 `INSTALLER`에 설치 프로그램 주소를, `JAVA`에 자바 25를 준다. 필수 모드는 Fugue(0.7은 0.25.5, 0.6은 0.23.7), Scalar 3.10.0이고 MixinBooter는 뺀다.
- 셰이더팩은 `CONFIG` 폴더에 `shaderpacks/`와 `optionsshaders.txt`(OptiFine) 또는 `config/shaders.properties`(Demonica)를 넣어 준다.
- 소프트웨어 렌더러(llvmpipe)가 셰이더팩을 돌리다 `SIGILL`로 꺼지면 모드 문제가 아니다. LLVM이 가상 머신의 CPU 이름만 보고 지원하지 않는 AVX-512 명령을 만든 것이다.
  `GALLIUM_OVERRIDE_CPU_CAPS=avx`를 주고, LLVM의 `llvm::sys::getHostCPUName()`이 `haswell`을 돌려주게 하는 작은 라이브러리를 `LD_PRELOAD`로 넣으면 실행된다.
