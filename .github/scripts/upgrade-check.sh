#!/usr/bin/env bash
# 覆盖升级检查：在模拟器上装旧版 APK -> 写标记数据 -> install -r 新版 -> 断言标记保留。
# 由 .github/workflows/release.yml 的 upgrade-check job 在模拟器内调用。
# 用法: upgrade-check.sh <old.apk> <new.apk>
#
# 方案说明（最简、只用现有设施，不依赖仪器测试代码）:
# - 旧版/新版都在同一 runner 上构建 debug 包，共用同一 debug 签名，install -r 不会因签名不一致被拒；
#   因此本检查验证的是「数据目录与 Room 数据库跨版本保留（含迁移）」，
#   不验证 release 证书连续性——签名包的覆盖升级另见发布包实测。
# - debug 包可 run-as，直接在应用私有目录写标记文件 files/upgrade_marker.txt，
#   并确认 databases/ 下已有 Room 数据库文件；升级后逐项断言仍在、内容不变。
# - 首跑教训（2026-12-27，run 52062991888）：install -r 后旧进程可能仍被 WindowManager 视为
#   顶层实例，am start 只投递 intent 而不拉起新进程；旧进程退出后 pidof 为空，被误判为
#   「新版启动后进程不存在」。因此 install -r 后先 force-stop，再冷启动并轮询等待进程，
#   启动后继续观察几秒排除闪退，失败时打印 logcat 便于定位。
# - 本地复现（2026-12-27）：旧版首次启动会弹出通知权限对话框（GrantPermissionsActivity），
#   它会一直占据顶层；即使 force-stop 应用，弹窗仍在，am start 仍只投递 intent。
#   因此安装后先 pm grant POST_NOTIFICATIONS 预授权，启动前再按 HOME 清掉可能的系统弹窗。
set -euo pipefail

OLD_APK="$1"
NEW_APK="$2"
PKG="com.xiangmeal.planner"
ACTIVITY="$PKG/.MainActivity"
MARKER="upgrade-marker-v1"

dump_crash_log() {
  echo "--- 最近日志（过滤崩溃/本应用）---"
  adb logcat -d -t 400 2>/dev/null | grep -iE 'AndroidRuntime|FATAL EXCEPTION|xiangmeal' | tail -n 40 || true
  echo "--- 日志结束 ---"
}

wait_pid() {
  local i
  for i in $(seq 1 40); do
    if adb shell pidof "$PKG" 2>/dev/null | tr -d '\r\n' | grep -q '[0-9]'; then
      return 0
    fi
    sleep 1
  done
  return 1
}

grant_notifications() {
  # 预授权开通知权限，避免首次启动弹出 GrantPermissionsActivity 占据顶层挡住后续 am start
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
}

cold_start() {
  local label="$1"
  echo "== 启动${label}"
  adb shell am force-stop "$PKG" || true
  adb shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
  sleep 2
  adb shell am start -W -n "$ACTIVITY" || true
  if ! wait_pid; then
    echo "::error::${label}启动后 40 秒内进程未出现"
    dump_crash_log
    exit 1
  fi
  # 启动后再观察几秒，避免「启动即崩溃」被瞬间出现的 pid 骗过
  sleep 5
  if ! adb shell pidof "$PKG" 2>/dev/null | tr -d '\r\n' | grep -q '[0-9]'; then
    echo "::error::${label}启动后很快退出（疑似崩溃）"
    dump_crash_log
    exit 1
  fi
}

adb wait-for-device

echo "== 安装旧版: $OLD_APK"
adb install "$OLD_APK"
grant_notifications

echo "== 首次启动旧版（触发建库/种子数据）"
cold_start "旧版"
sleep 5

echo "== 写标记数据并确认数据库文件存在"
printf '%s' "$MARKER" > /tmp/upgrade_marker.txt
adb push /tmp/upgrade_marker.txt /data/local/tmp/upgrade_marker.txt
adb shell run-as "$PKG" mkdir -p files
adb shell run-as "$PKG" cp /data/local/tmp/upgrade_marker.txt files/upgrade_marker.txt
DB_BEFORE="$(adb shell run-as "$PKG" ls databases/ | tr -d '\r')"
echo "升级前 databases/: $DB_BEFORE"
echo "$DB_BEFORE" | grep -q '\.db' || { echo "::error::旧版首次启动后未发现 Room 数据库文件"; exit 1; }

echo "== 覆盖安装新版: $NEW_APK"
adb shell am force-stop "$PKG" || true
adb install -r "$NEW_APK"
grant_notifications

echo "== 启动新版（触发可能的数据库迁移）"
cold_start "新版"

echo "== 断言标记数据保留"
MARKER_AFTER="$(adb shell run-as "$PKG" cat files/upgrade_marker.txt | tr -d '\r')"
if [ "$MARKER_AFTER" != "$MARKER" ]; then
  echo "::error::覆盖升级后标记数据丢失或变化: 期望 '$MARKER'，实际 '$MARKER_AFTER'"
  exit 1
fi
DB_AFTER="$(adb shell run-as "$PKG" ls databases/ | tr -d '\r')"
echo "升级后 databases/: $DB_AFTER"
echo "$DB_AFTER" | grep -q '\.db' || { echo "::error::覆盖升级后 Room 数据库文件不存在"; exit 1; }

echo "覆盖升级检查通过：标记数据与数据库文件在 install -r 后均保留。"
