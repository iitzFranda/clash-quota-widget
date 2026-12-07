# clash流量监控桌面组件

Android 12 或以上版本的桌面小组件。通过 HTTPS 读取一条 Clash 订阅公开给客户端的套餐元数据，显示已用流量、额度以及订阅服务返回的日期字段。默认 4×2，支持紧凑、横向和竖向布局。

## 安装与使用

从 [GitHub Releases](https://github.com/iitzFranda/clash-quota-widget/releases/latest) 下载签名 APK。Android 12 及以上版本可安装。使用同一签名的新版可直接覆盖安装并保留已有配置。

1. 首次打开时，在「订阅url」粘贴 HTTPS 订阅链接。旁边的 ⓘ 说明如何从 FlClash 复制链接。「订阅名称」可留空。
2. 保存并测试后，可从 App 或系统桌面添加小组件。再次打开 App 就能查看已用流量、总额及最近一次成功刷新时间，点订阅名称旁的铅笔可以编辑，可以在页面顶部下拉刷新，也可以点用量卡右上角刷新。
3. 点小组件主体打开 App，点右上角刷新。配置了订阅并添加组件后，系统约每 30 分钟择机更新。默认仅通过 VPN 刷新，也可在编辑订阅时选择使用手机当前网络。

桌面日期使用中文月日，例如「12月19日」。重置旁的粗体百分比表示周期已经过去的时间比例。周期进度大于或等于显示的已用流量占比时为绿色，小于时为红色。例如，流量已用 40%、周期已过 50%，表示截至此刻用量低于匀速使用的进度。

手动刷新时，组件会提示请求状态。流量发生变化时，进度条从旧读数过渡到新读数；用量相同时保持原位。

订阅链接经 Android Keystore 加密后存放在 App 私有存储。编辑时将地址留空即可沿用已保存的地址。刷新失败时保留最近一次成功的读数。

## 订阅兼容性

- 使用 HTTPS `HEAD`。服务端不支持 HEAD 或其响应缺少用量头时，退回 `GET` 取响应头。支持有限次数的 HTTPS 重定向。
- `subscription-userinfo` 需要提供 `upload`、`download`、`total`，单位为字节，`total` 需大于零。已用流量为上传与下载之和。缺少用量响应头时，设置页会提示。
- `expire` 是可选的服务到期秒时间戳。自定义的 `X-Subscription-Next-Reset` 也是可选的秒时间戳。缺少日期的订阅仍可显示流量。服务到期日显示到期时刻前一秒所在的本地日期，重置时刻按手机时区显示。
- 若服务商另提供可选的 `X-Subscription-Cycle-Start` 秒时间戳，组件按实际起止时刻计算周期进度。仅有下次重置时刻时，以手机时区向前推一个日历月，无障碍描述会注明估算口径；这种估算适用于月度订阅。缺少重置时间、已到重置时刻或当前时间不在该区间内时，组件隐藏周期比例。

## 构建与验证

安装 JDK 21、Android SDK API 36 和 Build Tools 35.0.0，将 `ANDROID_HOME` 指向 SDK。Gradle 版本由项目内的 Wrapper 固定。

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

调试包使用本机调试签名。覆盖已有安装需要使用与当前安装一致的签名，并使用递增的版本号。正式构建使用 `./gradlew :app:assembleRelease`，再用自己的密钥签名。

## 许可证

本项目原创代码采用 [MIT 许可证](LICENSE)。随项目分发的 Gradle Wrapper 保留其 Apache-2.0 许可声明。
