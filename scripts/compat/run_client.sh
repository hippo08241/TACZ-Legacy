#!/usr/bin/env bash
# 배포 jar를 실제 포지(또는 Cleanroom) 클라이언트에서 다른 모드와 함께 실행한다. 창은 가상 화면(Xvfb)에 띄운다.
#
#   scripts/compat/run_client.sh 이름 [모드.jar ...] [-- JVM 인자 ...]
#
# 환경 변수
#   JAVA       실행할 자바 (포지: 8, Cleanroom 0.6 이상: 25)
#   INSTALLER  설치 프로그램의 경로나 주소 (기본: 포지 1.12.2-14.23.5.2860)
#   TACZ       시험할 배포 jar (기본: build/libs에서 가장 최근 jar)
#   HARNESS    시험용 모드 jar (기본: build/harness에서 가장 최근 jar). 배포 jar와 같은 코드로 만든 것이어야 한다
#   SCENES     captures: 정규식에 맞는 장면만 캡처 (GuiParityCapture의 이름, 예: "world_.*|aim_acog")
#   CHECKS     mouse,materials,hurt,combat 중에서 쉼표로 고름 (화면 캡처 대신 동작만 확인)
#   CONFIG     실행 폴더에 그대로 복사할 폴더 (모드 설정, shaderpacks 등)
#   DISPLAY_NO 가상 화면 번호 (기본 90), TIMEOUT 제한 시간(초, 기본 300)
#
# 결과: run/compat/out/이름.log, run/compat/shots/이름/
# 필수 모드(포지: MixinBooter와 Forgelin-Continuous, Cleanroom: Fugue, Scalar, Forgelin-Continuous)도 모드 목록에 넣어야 한다.
set -euo pipefail
cd "$(dirname "$0")/../.."
ROOT=$PWD; HOME_DIR=$ROOT/run/compat; NAME=${1:?이름이 필요합니다}; shift
MODS=(); while [ $# -gt 0 ] && [ "$1" != -- ]; do MODS+=("$(realpath "$1")"); shift; done
[ $# -gt 0 ] && shift
: "${JAVA:=java}" "${DISPLAY_NO:=90}" "${TIMEOUT:=300}"
: "${INSTALLER:=https://maven.minecraftforge.net/net/minecraftforge/forge/1.12.2-14.23.5.2860/forge-1.12.2-14.23.5.2860-installer.jar}"
: "${TACZ:=$(ls -t build/libs/*.jar | grep -v -e '-dev' -e sources | head -1)}"
: "${HARNESS:=$(ls -t build/harness/*.jar | grep -v -e '-dev' | head -1)}"

RUN=$HOME_DIR/runs/$NAME; LOG=$HOME_DIR/out/$NAME.log; SHOTS=$HOME_DIR/shots/$NAME
rm -rf "$RUN" "$SHOTS"; mkdir -p "$RUN/mods" "$SHOTS" "$(dirname "$LOG")"
for mod in "$(realpath "$TACZ")" "$(realpath "$HARNESS")" ${MODS[@]+"${MODS[@]}"}; do ln -s "$mod" "$RUN/mods/"; done
printf '%s\n' pauseOnLostFocus:false guiScale:2 soundCategory_master:0.0 lang:en_us tutorialStep:none enableVsync:false renderDistance:6 > "$RUN/options.txt"
[ -z "${CONFIG:-}" ] || cp -r "$CONFIG/." "$RUN/"

SMOKE=(-Dtacz.focusedSmoke=true -Dtacz.focusedSmoke.autoWorld=true -Dtacz.focusedSmoke.clearWeather=true
  -Dtacz.focusedSmoke.freezeWorldTime=true -Dtacz.focusedSmoke.worldTime=6000 -Dtacz.audio.preflight=false)
if [ -n "${CHECKS:-}" ]; then
  SMOKE+=("-Dtacz.focusedSmoke.compat=$CHECKS" -Dtacz.focusedSmoke.compatOnly=true); DONE=COMPAT_DONE
elif [ -n "${SCENES:-}" ]; then
  SMOKE+=(-Dtacz.focusedSmoke.disableExplosive=true -Dtacz.focusedSmoke.refitPreview=true -Dtacz.focusedSmoke.passAfterRefit=true
    "-Dtacz.focusedSmoke.parityOut=$SHOTS" "-Dtacz.focusedSmoke.parityOnly=$SCENES"); DONE=PARITY_DONE
else
  DONE='FocusedSmoke\] (PASS|FAIL)'
fi
python3 -I scripts/compat/launch.py "$HOME_DIR/cache" "$INSTALLER" "$RUN" "$RUN/args.txt" -Xmx2560m "${SMOKE[@]}" "$@" -- --width 854 --height 480

Xvfb ":$DISPLAY_NO" -screen 0 1280x720x24 +extension GLX > /dev/null 2>&1 & XVFB=$!
GAME=; stop() { [ -z "$GAME" ] || kill "$GAME" 2> /dev/null || true; sleep 1; [ -z "$GAME" ] || kill -9 "$GAME" 2> /dev/null || true; kill "$XVFB" 2> /dev/null || true; }
trap stop EXIT
sleep 1; mapfile -t ARGS < "$RUN/args.txt"
(cd "$RUN" && DISPLAY=":$DISPLAY_NO" LIBGL_ALWAYS_SOFTWARE=1 exec "$JAVA" "${ARGS[@]}") > "$LOG" 2>&1 < /dev/null & GAME=$!
for ((second = 0; second < TIMEOUT; second++)); do
  kill -0 "$GAME" 2> /dev/null || break
  if grep -aqE "$DONE|Crash report saved|This crash report has been saved|MissingModsException" "$LOG"; then sleep 3; break; fi
  sleep 1
done
grep -aoE "FocusedSmoke\] (PASS|FAIL).{0,80}|COMBAT .*|HURT .*|MATERIAL.*|DESYNC.*|COMPAT_STEP_FAIL.*|PARITY_STEP_FAIL.*|MissingModsException.*|PARITY_DONE|COMPAT_DONE|---- Minecraft Crash Report ----" "$LOG" | sort -u || true
grep -aqE "$DONE" "$LOG" || { echo "끝까지 실행되지 않음: $LOG" >&2; exit 1; }
