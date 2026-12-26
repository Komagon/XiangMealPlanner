#!/usr/bin/env bash
# 覆盖升级检查：在模拟器上装旧版 APK -> 写标记数据 -> install -r 新版 -> 断言标记保留。
# 由 .github/workflows/release.yml 的 upgrade-check job 在模拟器内调用。
# 用法: upgrade-check.sh <old.apk> <new.apk>
#
# 方案说明（最简、只用现有设施，不依赖仪器测试代码）:
# - 旧版/新版都在同一 runner 上构建 debug 包，共用同一 debug 签名，install -r 不会因签名不一致被拒；
#   因此本检查验证的是「数据目录与 Room 数据库跨版本保留（含迁移）」，
#   不验证 release 证书连续性——那要等签名 Secrets 配好后用签名包再验（见 PR 描述）。
# - debug 包可 run-as，直接在应用私有目录写标记文件 files/upgrade_marker.txt，
#   并确认 databases/ 下已有 Room 数据库文件；升级后逐项断言仍在、内容不变。
# - 未真机验证，以 CI 首跑结果为准；若旧版 versionCode 高于新版，install -r 会按系统规则拒绝（降级），属预期失败。
set -euo pipefail

OLD_APK="$1"
NEW_APK="$2"
PKG="com.xiangmeal.planner"
MARKER="upgrade-marker-v1"

adb wait-for-device

echo "== 安装旧版: $OLD_APK"
adb install "$OLD_APK"

echo "== 首次启动旧版（触发建库/种子数据）"
adb shell am start -n "$PKG/.MainActivity"
sleep 10

echo "== 写标记数据并确认数据库文件存在"
printf '%s' "$MARKER" > /tmp/upgrade_marker.txt
adb push /tmp/upgrade_marker.txt /data/local/tmp/upgrade_marker.txt
adb shell run-as "$PKG" mkdir -p files
adb shell run-as "$PKG" cp /data/local/tmp/upgrade_marker.txt files/upgrade_marker.txt
DB_BEFORE="$(adb shell run-as "$PKG" ls databases/ | tr -d '\r')"
echo "升级前 databases/: $DB_BEFORE"
echo "$DB_BEFORE" | grep -q '\.db' || { echo "::error::旧版首次启动后未发现 Room 数据库文件"; exit 1; }

echo "== 覆盖安装新版: $NEW_APK"
adb install -r "$NEW_APK"

echo "== 启动新版（触发可能的数据库迁移）"
adb shell am start -n "$PKG/.MainActivity"
sleep 10
adb shell pidof "$PKG" >/dev/null || { echo "::error::新版启动后进程不存在"; exit 1; }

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
