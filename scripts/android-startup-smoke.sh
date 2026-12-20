#!/usr/bin/env bash
set -euo pipefail

adb wait-for-device
booted="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"
if [ "$booted" != "1" ]; then
  echo "El emulador no alcanzó sys.boot_completed=1. Diagnóstico:"
  adb devices -l || true
  adb logcat -d -t 500 || true
  exit 1
fi

test -f app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell input keyevent 82 || true
adb logcat -c || true
adb shell am force-stop com.jonhararagi.animeart

set +e
start_output="$(timeout 60s adb shell am start -W -n com.jonhararagi.animeart/.MainActivity 2>&1)"
start_status=$?
set -e
printf '%s\n' "$start_output"

sleep 5
set +e
pid="$(timeout 10s adb shell pidof com.jonhararagi.animeart 2>/dev/null | tr -d '\r')"
pid_status=$?
top_activity="$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 'mResumedActivity.*com.jonhararagi.animeart/.MainActivity' | tr -d '\r')"
set -e

if [ "$pid_status" -ne 0 ] || ! printf '%s' "$pid" | grep -q '[0-9]'; then
  echo "MainActivity no dejó un proceso vivo (pidof exit=$pid_status, pid='$pid'). Logcat:"
  adb logcat -d -t 500 || true
  exit 1
fi

if [ "$start_status" -ne 0 ] || ! printf '%s' "$start_output" | grep -q 'Status: ok'; then
  echo "am start -W no confirmó Status: ok. Proceso=$pid. Activity resumida='$top_activity'. Logcat:"
  adb logcat -d -t 500 || true
  exit 1
fi

if [ -z "$top_activity" ]; then
  echo "El proceso sigue vivo pero MainActivity no figura como actividad resumida. Proceso=$pid. Logcat:"
  adb logcat -d -t 500 || true
  exit 1
fi

if adb logcat -d -t 500 | grep -q 'FATAL EXCEPTION'; then
  echo "Startup smoke detectó FATAL EXCEPTION. Proceso=$pid. Logcat:"
  adb logcat -d -t 500 || true
  exit 1
fi

wait_for_ui_marker() {
  local marker="$1"
  local attempts="$2"
  for _ in $(seq 1 "$attempts"); do
    adb shell uiautomator dump /sdcard/animeart-window.xml >/dev/null
    local xml
    xml="$(adb shell cat /sdcard/animeart-window.xml 2>/dev/null | tr -d '\r')"
    if printf '%s' "$xml" | grep -Fq "$marker"; then return 0; fi
    sleep 1
  done
  return 1
}

if ! wait_for_ui_marker "Crear un diseño" 30; then
  echo "La pantalla nativa de biblioteca no mostró el control Crear un diseño. Proceso=$pid. UI y logcat:"
  adb shell uiautomator dump /sdcard/animeart-window.xml >/dev/null || true
  adb shell cat /sdcard/animeart-window.xml || true
  adb logcat -d -t 800 || true
  exit 1
fi
echo "Startup nativo PASS: pid=$pid; MainActivity=$top_activity; pantalla=KapiArt biblioteca local"

# The first launch above verifies the native-first home. Open the retained WebView
# editor explicitly for the online/offline compatibility and Service Worker checks.
adb shell am force-stop com.jonhararagi.animeart
adb logcat -c || true
set +e
web_start_output="$(timeout 60s adb shell am start -W --ez com.jonhararagi.animeart.OPEN_FULL_EDITOR true -n com.jonhararagi.animeart/.MainActivity 2>&1)"
web_start_status=$?
set -e
printf '%s\n' "$web_start_output"
sleep 5
web_pid="$(timeout 10s adb shell pidof com.jonhararagi.animeart 2>/dev/null | tr -d '\r')"
web_top_activity="$(adb shell dumpsys activity activities 2>/dev/null | grep -m1 'mResumedActivity.*com.jonhararagi.animeart/.MainActivity' | tr -d '\r')"
if [ -z "$web_pid" ] || ! printf '%s' "$web_pid" | grep -q '[0-9]' ||
   [ "$web_start_status" -ne 0 ] || ! printf '%s' "$web_start_output" | grep -q 'Status: ok' ||
   [ -z "$web_top_activity" ]; then
  echo "No se pudo abrir el editor WebView explícitamente. Proceso=$web_pid. Activity='$web_top_activity'. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi
pid="$web_pid"
top_activity="$web_top_activity"
if ! adb logcat -d -t 500 | grep -q 'com.android.webview:sandboxed_process'; then
  echo "El editor WebView no inició su renderer. Proceso=$pid. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi
if adb logcat -d -t 500 | grep -q 'FATAL EXCEPTION'; then
  echo "El arranque del editor WebView produjo FATAL EXCEPTION. Proceso=$pid. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi

echo "Startup WebView PASS: pid=$pid; MainActivity=$top_activity; renderer=active"
wait_for_log_marker() {
  local marker="$1"
  local attempts="$2"
  for _ in $(seq 1 "$attempts"); do
    if adb logcat -d -t 1200 | grep -Fq "$marker"; then
      return 0
    fi
    sleep 1
  done
  return 1
}

cache_name="$(sed -n 's/^const CACHE_NAME = "\(animeart-web-shell-v[0-9][0-9]*\)";/\1/p' web/service-worker.js | head -n 1)"
shell_count="$(sed -n '/^const APP_SHELL = \[/,/^\];/p' web/service-worker.js | grep -o '"\./[^"]*"' | wc -l | tr -d ' ')"
required_count="$(sed -n '/^const OFFLINE_REQUIRED_RESOURCES = \[/,/^\];/p' web/app.js | grep -o '"\./[^"]*"' | wc -l | tr -d ' ')"
if [ -z "$cache_name" ] || [ "$shell_count" -lt 1 ] || [ "$required_count" -lt 1 ]; then
  echo "Could not derive the current offline cache contract from canonical web sources."
  exit 1
fi
ready_marker="\"registered\":true,\"active\":true,\"cache\":\"$cache_name\",\"cachedCount\":$shell_count,\"requiredCount\":$required_count,\"missing\":[],\"canvas\":true"
if ! wait_for_log_marker "$ready_marker" 30; then
  echo "No se demostró SW ACTIVE + CACHE $shell_count/$required_count antes de offline. Cache esperado=$cache_name. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi
echo "ANIMEART_OFFLINE_DIAGNOSTIC registered=true active=true cache=$cache_name cachedCount=$shell_count requiredCount=$required_count missing=[] canvas=true phase=online-ready"

echo "NETWORK OFF will be enforced by Android emulator airplane mode + WebView offline mode"
adb shell cmd connectivity airplane-mode enable || true
adb shell settings put global airplane_mode_on 1 || true
adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >/dev/null 2>&1 || true
network_state="$(adb shell settings get global airplane_mode_on 2>/dev/null | tr -d '\r')"
if [ "$network_state" != "1" ]; then
  echo "Android emulator no confirmó airplane mode=ON. Estado='$network_state'."
  adb shell settings get global airplane_mode_on || true
  adb logcat -d -t 800 || true
  exit 1
fi
echo "NETWORK OFF confirmado por Android emulator airplane mode"
adb logcat -c
adb shell am force-stop com.jonhararagi.animeart
set +e
offline_output="$(timeout 60s adb shell am start -W --ez com.jonhararagi.animeart.OPEN_FULL_EDITOR true --ez animeart_offline_validation true -n com.jonhararagi.animeart/.MainActivity 2>&1)"
offline_status=$?
set -e
printf '%s\n' "$offline_output"
sleep 5

offline_pid="$(timeout 10s adb shell pidof com.jonhararagi.animeart 2>/dev/null | tr -d '\r')"
if [ -z "$offline_pid" ] || ! printf '%s' "$offline_pid" | grep -q '[0-9]'; then
  echo "Offline reload no dejó el proceso vivo. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi
if [ "$offline_status" -ne 0 ] || ! printf '%s' "$offline_output" | grep -q 'Status: ok'; then
  echo "Offline reload no confirmó Status: ok. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi
if ! wait_for_log_marker 'ANIMEART_OFFLINE_INTENT=true' 30; then
  echo "Offline reload no confirmó animeart_offline_validation=true."
  adb logcat -d -t 1200 || true
  exit 1
fi

if ! wait_for_log_marker 'ANIMEART_OFFLINE_NETWORK webViewBlockNetworkLoads=true; webViewCacheMode=3; serviceWorkerBlockNetworkLoads=true' 30; then
  echo "Offline reload no demostró network OFF real en WebView."
  adb logcat -d -t 1200 || true
  exit 1
fi

if ! wait_for_log_marker "$ready_marker" 30; then
  echo "Offline reload no demostró Service Worker ACTIVE + caché completa + JavaScript + Canvas. Cache esperado=$cache_name, recursos=$shell_count/$required_count. Logcat:"
  adb logcat -d -t 1200 || true
  exit 1
fi
echo "ANIMEART_OFFLINE_DIAGNOSTIC registered=true active=true cache=$cache_name cachedCount=$shell_count requiredCount=$required_count missing=[] canvas=true phase=offline-recovery"


if adb logcat -d -t 800 | grep -q 'FATAL EXCEPTION'; then
  echo "Offline smoke detectó FATAL EXCEPTION. Logcat:"
  adb logcat -d -t 800 || true
  exit 1
fi

echo "OFFLINE VALIDATION PASS: network=WebView blockNetworkLoads + LOAD_CACHE_ONLY; reload=PASS; AnimeArt=PASS; JavaScript=PASS; Canvas=PASS"
adb shell cmd connectivity airplane-mode disable || true
adb shell settings put global airplane_mode_on 0 || true
adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state false >/dev/null 2>&1 || true
adb shell svc wifi enable >/dev/null 2>&1 || true
adb shell am force-stop com.jonhararagi.animeart
