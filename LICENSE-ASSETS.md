# 에셋 라이선스

이 저장소의 `src/main/resources/assets/tacz`에는 원작 **Timeless and Classics Guns Zero (TACZ)**의 에셋이 들어 있습니다.
코드 라이선스(GNU GPL 3.0, [LICENSE](LICENSE))는 이 에셋에 적용되지 않습니다.
에드온의 파일은 여기에 해당하지 않습니다. `assets/tacz_addons`는 GPL 3.0, `assets/tacznpcs`는 MIT([LICENSE-TACZNPCS.txt](LICENSE-TACZNPCS.txt))입니다.

- **저작물**: TACZ의 그림, 모델, 애니메이션, 소리, 번역문, 기본 총기 팩(`custom/tacz_default_gun`)
- **저작자**: TACZ Dev Team (Serene Wave Studio | Timeless Squad) — 아트: NekoCrane, Receke, Pos_2333
- **출처**: <https://github.com/MCModderAnchor/TACZ>
- **라이선스**: [CC BY-NC-ND 4.0 (저작자표시-비영리-변경금지 4.0 국제)](https://creativecommons.org/licenses/by-nc-nd/4.0/deed.ko)
  ([법률 문서](https://creativecommons.org/licenses/by-nc-nd/4.0/legalcode.ko))

요약하면, 저작자를 표시하고 비영리로만 쓸 수 있으며, 에셋을 고친 것을 배포할 수 없습니다. 정확한 조건은 위 법률 문서를 따릅니다.
에셋은 현재 상태 그대로 제공되며, 라이선스가 정한 범위에서 어떤 보증도 하지 않습니다.

## 원본과 다른 점

내용은 원본 그대로이고, Minecraft 1.12.2가 읽을 수 있도록 형식만 바꾼 파일이 있습니다.

- 번역 파일: `.json`을 `.lang` 형식으로 옮김. 이 포트에만 있는 항목은 따로 추가함
- 블록 상태 JSON: 1.12 형식으로 옮김
- 블록·아이템 모델 JSON: 바닐라 그림 경로(`block/` → `blocks/`)와 최상위 `parent`만 바꿈. 모델 모양은 그대로임
- `sounds.json`: 이 포트에서 쓰는 항목을 추가함

에셋을 고쳐야 할 것 같으면 파일을 바꾸지 말고, 코드에서 읽을 때 처리하세요.
