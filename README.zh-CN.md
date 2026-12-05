# SuMyOWW212

SuMyOWW212 是面向 OPPO Watch 3（OWW212）的实验性 Android 应用，提供 Miuix/Material 双界面、设备专用临时 ROOT 流程和基础超级用户管理。

> 项目状态：设备专用研究软件。仅在项目检查覆盖的硬件与固件上使用。能够构建 APK 不代表 ROOT 流程已经在所有手表上安全或兼容。

## 项目范围

项目面向基于 Android 11、内核 5.4.134 的 OPPO Watch 3 固件。应用内包含当前流程所需的设备资产和脚本，包括 CVE-2024-31317 自举路径与基于 DirtyFrag 的载荷路径。这些组件具有敏感性并且依赖固件，发布前必须在真实设备上单独验证。

应用提供：

- Miuix 与 Material 两套界面，支持浅色、深色和跟随系统配色。
- ROOT 尝试前的设备与固件前置检查。
- 临时 ROOT 状态、终端和逐应用授权管理。
- 本地渲染发行说明和 GitHub Releases 更新检查。
- 对工作流所需权限和适用范围的明确说明。

设备重启后临时 ROOT 运行状态会失效，但持久化全局设置不会自动重置。本项目不面向 Google Play 发布，因为它使用设备管理和特权权限，需要通过应用商店之外的安装与激活流程完成配置。

## 支持目标

- OWW212（Watch 3）：保留 CVE 自举；无 CVE 权限时可使用 Shizuku。
- OWW211（Watch 3 Pro）：仅走 Shizuku，不执行 CVE 设置注入，也不回退到 uid2000 TCP 服务。
- 固件：Android 11，各机型对应的 `${型号}_11_A.142`；内核为 `5.4.134-perf-00522` 构建。

路由选择不等于整条 ROOT 载荷已在该机型实测。OWW211 的 Shizuku 路径仍需对应固件的真机验证。

不要在其他设备或固件上运行。载荷资产不是通用 Android ROOT 工具。

## 卡开机动画时的恢复

旧版 CVE 注入失败可能残留 `hidden_api_blacklist_exemptions`，导致 Zygote 无法正常启动应用。
若 ADB 仍在线、电脑已获调试授权，并确认是该流程的残留，可执行：

```sh
adb shell "settings put global hidden_api_blacklist_exemptions ''"
adb shell settings get global hidden_api_blacklist_exemptions
# 确认读回为空后，再重启：
adb reboot
```

新版在写入前备份原值，正常结束、异常及取消时恢复并校验；恢复失败则阻止继续提权。
强杀或断电可能使清理来不及执行，更新 APK 不能替代已经卡开机设备的 ADB 恢复。
完整步骤、适用条件及限制见 [恢复说明](docs/RECOVERY.md)。

## 构建

项目使用 Gradle Wrapper。准备 JDK 21、Android SDK Platform 37 和 Build Tools 37.0.0 后运行：

    ./gradlew :app:testDebugUnitTest :app:lintRelease
    ./gradlew :app:assembleRelease

Release APK 位于 app/build/outputs/apk/release/。发布签名通过 Gradle 用户属性配置，密钥库和密码必须保存在仓库外。详见 docs/BUILDING.md。

## 安全与权限

Manifest 声明了 MANAGE_EXTERNAL_STORAGE、QUERY_ALL_PACKAGES、WRITE_SECURE_SETTINGS、Shizuku provider 访问和网络权限，因为应用的设备管理流程需要这些能力。这些权限会在源码中明确列出，不能替代安全审查。安全问题请见 SECURITY.md，权限边界请见 docs/ARCHITECTURE.md。

## 仓库结构

- app/src/main/java/com/sumy/oww212/：应用和界面源码。
- app/src/main/assets/：设备专用脚本、载荷块和运行时资产。
- app/src/main/jniLibs/：自举所需的 native 库。
- translations/：供维护者参考的翻译源文件，只有发布语言会打包。
- docs/：公开的构建与架构文档。

内部审查记录、设备 dump、日志、生成的 APK 和本地签名材料不会纳入版本控制。

## 贡献

提交 Pull Request 前请阅读 CONTRIBUTING.md。载荷、native 代码、权限、daemon 鉴权或更新接口的修改必须附带明确的测试记录和安全审查说明。

## 致谢与许可

界面基于 KernelSU、Miuix、Jetpack Compose 和 Material Design 的开源工作；源码中保留了必要的上游署名。设备专用 DirtyFrag 资产来源于 LOkkl 的 OPPO Watch 3 项目：https://github.com/lokkl-LZY/OPPOwatch3-pro-dfroot，并按 THIRD_PARTY_NOTICES.md 中记录的上游 MIT 许可注明。

本项目采用 GNU General Public License v3.0；设备专用 DirtyFrag 来源按 THIRD_PARTY_NOTICES.md 中记录的上游 MIT 许可注明。详见 LICENSE。

## 发布版本

已发布的 APK 和发行说明见 https://github.com/Furruka/SuMyOWW212-NEXT/releases。
