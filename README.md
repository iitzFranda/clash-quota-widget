# clash流量监控桌面组件

Android 12 或以上版本的桌面小组件。通过 HTTPS 读取一条 Clash 订阅公开给客户端的套餐元数据，显示已用流量、额度以及订阅服务返回的日期字段。默认 4×2，支持紧凑、横向和竖向布局。

## 使用

1. 打开 App，在「订阅url」粘贴 HTTPS 订阅链接。点旁边的信息图标可查看从 FlClash 复制链接的步骤。订阅名称可留空，默认显示「Clash 订阅」。
2. 点「保存并测试刷新」，然后点「添加桌面小组件」，或从系统桌面的小组件列表添加。
3. 默认仅通过 VPN 刷新。有需要时可关闭「仅通过 VPN 刷新」并保存，此时使用手机当前网络。桌面有组件且订阅已配置时，系统约每 30 分钟择机刷新。点组件刷新图标可手动刷新。箭头转动并显示「刷新中」，成功后进度条从零填到本次用量。

订阅链接经 Android Keystore 加密后存放在 App 私有存储。修改名称或网络选项时可以将地址留空，继续使用已保存的地址。刷新失败时保留最近一次成功读数。

## 订阅兼容性

- 使用 HTTPS `HEAD`。服务端不支持 HEAD 或其响应缺少用量头时，退回 `GET` 取响应头。支持有限次数的 HTTPS 重定向。
- `subscription-userinfo` 需要提供 `upload`、`download`、`total`，单位为字节，`total` 需大于零。已用流量为上传与下载之和。缺少用量响应头时，设置页会提示。
- `expire` 是可选的服务到期秒时间戳。自定义的 `X-Subscription-Next-Reset` 也是可选的秒时间戳。缺少日期的订阅仍可显示流量。服务到期日显示到期时刻前一秒所在的本地日期，重置时刻按手机时区显示。

## 构建与验证

安装 JDK 21、Android SDK API 36 和 Build Tools 35.0.0，将 `ANDROID_HOME` 指向 SDK。Gradle 版本由项目内的 Wrapper 固定。

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

调试包使用本机调试签名。覆盖已有安装需要使用与当前安装一致的签名，并使用递增的版本号。正式构建使用 `./gradlew :app:assembleRelease`，再用自己的密钥签名。
