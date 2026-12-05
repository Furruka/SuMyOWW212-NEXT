# Zygote setting recovery / 开机动画卡住时的恢复

## Affected setting

The CVE-2024-31317 bootstrap intentionally writes a temporary multiline value to
`hidden_api_blacklist_exemptions`. This is part of the existing shell bootstrap,
not an ordinary hidden-API preference. A value left behind by a failed attempt
can interfere with later Zygote requests. Removing the bootstrap outright would
also remove the app's CVE-based shell activation.

旧版流程只在正常返回路径清空设置，且没有检查设置写入是否成功。异常、取消或写入失败
可能导致残留。已报告的症状包括开机动画不结束、ADB 仍在线、桌面启动反复失败，日志中
出现 Zygote `Invalid wire format`。这些症状不能单独证明一定是同一原因。

## Recovery with authorized ADB

仅适用于设备的 `adbd` 仍可连接、且已允许当前电脑调试的情况。先确认设备和设置：

```sh
adb devices
adb shell settings get global hidden_api_blacklist_exemptions
```

如果确认残留来自该提权流程（例如值为 `LClass1;->method1(`，或以工具对应的多行载荷开头），
执行清空并读回验证。外层双引号用于将内部空字符串传给设备端 shell：

```sh
adb shell "settings put global hidden_api_blacklist_exemptions ''"
adb shell settings get global hidden_api_blacklist_exemptions
```

读回必须为空；若报错、仍有残留或无法读回，不要把它当成已恢复，也不要继续提权。
确认清空后再执行：

```sh
adb reboot
```

多台设备同时连接时，在每条 `adb` 命令后使用 `-s <设备序列号>` 选择正确设备。
这个恢复步骤只修改上述全局设置，不包含刷机、解锁或擦除数据。不要随意清空与本工具无关的
正常隐藏 API 配置。

重启后可检查：

```sh
adb shell getprop sys.boot_completed
adb shell getprop init.svc.bootanim
```

正常启动时，前者应为 `1`，后者通常为 `stopped`；还需确认桌面能够正常使用。

## Safeguards and limits

- 先恢复旧残留，再检查提权目标；恢复不会因设备不受支持而被跳过。
- 新的设备操作仅接受 OWW212 / OWW211、Android 11、各型号对应的 A.142 固件和
  `5.4.134-perf-00522` 内核构建。OWW212 保留 CVE 自举；OWW211 只走 Shizuku，
  不写入 CVE 载荷，也不使用旧 uid2000 TCP 服务。路由选择不代表 ROOT 载荷已经完成真机验证。
- 临时写入前同步保存安全基线；所有设置写入必须成功且完整读回一致。
- 正常返回、异常及协程取消都先恢复原安全值并验证。恢复失败时保留恢复记录、阻止后续提权，
  并显示 ADB 恢复命令；不会仅因已有 Shell 可用而忽略恢复失败。
- 应用启动时尝试恢复尚未完成的操作；激活脚本也会检查已知旧版残留。

应用内恢复依赖进程仍能运行，或之后还能启动。`finally` 和本地恢复记录都不能保证在
强杀、强制停止、系统崩溃或断电后立即执行。若残留已经阻止应用启动，更新 APK 本身不能
替代 ADB 恢复。无法连接 ADB 时，这份说明不提供未经验证的刷机或数据擦除方案。

这些保护没有改变原载荷或利用时序，也不构成所有硬件上的安全保证。发布前仍需在受支持
设备上验证正常操作与错误处理。
