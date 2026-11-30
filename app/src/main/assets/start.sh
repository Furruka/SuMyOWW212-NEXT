#!/system/bin/sh
# ============================================================
#  SuMy OWW212 —— 电脑激活脚本（类似 Shizuku 的「通过 adb 启动」）
#  由 App 首次启动时导出到外部 files 目录，用一条 adb 命令执行：
#    adb shell sh /sdcard/Android/data/com.furruka.sumyoww212.next/files/start.sh
#  作用：授予 CVE 自举所需的 WRITE_SECURE_SETTINGS；通知/电池白名单可选。
#  只需一次，之后永久有效；提权在手表上点几下即可。
# ============================================================
PKG=com.furruka.sumyoww212.next

echo "=== SuMy OWW212 激活开始 ==="

echo "[1/3] 授予 WRITE_SECURE_SETTINGS（CVE 自举必需）..."
pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS 2>&1

echo "[2/3] 通知权限（Android 11 无此项，自动跳过）..."
if dumpsys package "$PKG" 2>/dev/null | grep -q POST_NOTIFICATIONS; then
    pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>&1
else
    echo "skip: POST_NOTIFICATIONS not declared on this Android"
fi

echo "[3/3] 加入电池白名单..."
dumpsys deviceidle whitelist +"$PKG" 2>&1

echo "--- 校验 ---"
if dumpsys package "$PKG" 2>/dev/null | grep -q "WRITE_SECURE_SETTINGS: granted=true"; then
    echo "[OK] 激活成功！现在在手表上打开 SuMy，点『开始提权』即可。"
else
    echo "[FAIL] WRITE_SECURE_SETTINGS 未授予，请确认手表已开启 USB 调试并允许了本机。"
fi
echo "=== SuMy OWW212 激活结束 ==="
