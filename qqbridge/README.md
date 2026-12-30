# 云途QQ·轻途 0.1.0-lr.1

## 安装

1. 安装轻途桌面 0.5 和 Yuntu-QQ-LightRoad-0.1.0-lr.1.apk。云途需要 Android 4.4 或更高版本。
2. 选择「轻途设置 → 音乐播放器 → 云途QQ·轻途」。已有固定侧栏图标时，可将对应位置改成「跟随音乐应用」。
3. 在联动版中自行登录，播放有时间标签的歌曲，按 HOME 返回桌面。卡片显示当前句和下一句。暂停时两行停在原位，继续播放后重新同步，换歌或停止时清除旧内容。纯音乐、蓝牙和无时间信息的曲目没有同步歌词。
4. 联动版无需开启云途悬浮窗或给轻途授予通知使用权。原版的通知权限可在系统中撤销。基础上一首、暂停和下一首使用联动版自身的媒体按键接收器。

原包使用独立签名。此版本使用本地测试密钥重新签名，包名改为 `io.github.yuntumusic.lr`，原版 `io.github.yuntumusic.qq` 可保留。两版拥有独立账户、播放队列和偏好设置。请避免两个播放器同时播放或开机自启。

## 可重复构建

此目录提供修改代码、编译桩和重建脚本。QQ 接口、原有播放服务、登录和资源来自你提供的 APK。并未恢复此前遗失的整套 QQ 工程。参考了[你的云途原项目](https://github.com/jiangpengcheng/yuntu-music)的播放与浮窗结构。

使用 JDK 17、PowerShell 7、SDK Platform 30、Build Tools 34.0.0 和 JADX 1.5.1 的全依赖 JAR。将原始 QQ APK 放在工程根目录，先构建轻途以确保本地测试密钥存在。

```powershell
./build.ps1
./qqbridge/build.ps1 -JadxJar 'D:\jadx\lib\jadx-gui-1.5.1-all.jar'
./tests/qqbridge/build.ps1
```

脚本只接受 SHA-256 为 `29F5C69B2DAF74525F2D51881BBFC6DA0BEE797BEE387F3FE3D444E6DF234849` 的原始云途音乐·QQ rc.4。可用 `-InputApk` 指定原包路径。脚本只把 LyricBridge 编入原有代码，Stubs 仅供编译时类型检查。以后要覆盖同一联动版，需要保管当前构建使用的 local.jks。源码包不包含签名密钥、原始 APK 或原来的账号数据。

## 数据流程

- 复用 FloatingPlayer 的曲目缓存、异步加载和播放服务已有的更新时机，启用联动无需显示云途悬浮窗。对有时间标签的歌词，按播放位置定位当前行。距离下一行不足 1 秒时可额外安排一次短延时更新，实际同步精度仍受原播放器位置刷新的影响。
- 通过 `cn.lightroad.home.LYRIC` 只向 `cn.lightroad.home` 的运行中接收器发送。字段为字符串 `title`、`artist`、`line`、`next` 和布尔量 `playing`。仅在轻途位于前台并选用联动版时接收。播放时约每 3 秒、暂停时约每 12 秒补发，方便重新回到桌面。若播放进程异常退出，轻途 20 秒未收到新的状态会清掉过期内容。
- 定向广播只限制接收方，不能证明发送方身份。轻途仅将这些字段用于显示，不根据广播启动应用、执行媒体控制或保存歌词。

## Android 4.4 测试

只在空白测试模拟器运行以下指令。安装联动版和轻途后，首次测试时让轻途首页处于前台。测试包使用同一签名，直接调用实际播放服务内的广播逻辑。它只在内存中提供虚构的曲目、位置和两行测试文字，不登录、不播放歌曲、不访问曲库。

```powershell
adb -s emulator-5582 install -r dist/Yuntu-QQ-LightRoad-0.1.0-lr.1.apk
adb -s emulator-5582 install -r dist/LightRoad-0.5.apk
adb -s emulator-5582 install -r build/qqbridge/qqbridge-test.apk
adb -s emulator-5582 shell am start -n cn.lightroad.home/.Home
adb -s emulator-5582 shell am instrument -w -r -e frame true cn.lightroad.qqbridge/io.github.yuntumusic.lr.MusicBridgeCheck
```

依次检查 FRAME、PAUSE、SEEK 和 STOPPED 四个阶段，最终结果应为 `test=PASS`。验证范围不包括 QQ 登录、在线歌曲服务、真实网络歌词或 CS11 实车音频。
