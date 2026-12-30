# 轻途内置音乐

从音乐页点左栏齿轮，在「设置 → 音乐 → 播放音源」选择网易云、QQ 音乐或蓝牙。切换会停止当前播放。底部共用一组播放键，右滑返回首页。

- **网易云**　在「网易云音乐账号」点「扫码登录」，用手机网易云音乐扫码确认。二维码过期可刷新。
- **QQ 音乐**　在「QQ 音乐账号」选择微信或 QQ 扫码。沿用之前内置版的账号和播放队列。
- **蓝牙**　先在系统中连接手机。蓝牙模式隐藏在线账号、音质和 FM 设置，音乐页只开放蓝牙播放。手机发送的元数据由原蓝牙模块处理。

在线音源共享正在播放、歌单、私人 FM 和搜索页面。登录状态、收藏和队列按平台区分。退出当前账号会清理对应队列。独立版的账号、播放队列和设置保存在其他应用的私有目录，首次使用内置版需重新登录。实际可播放范围、试听及音质由账号权限和服务端决定。

轻途「设置 → 音乐」集中管理音质、每批歌曲数、蓝牙歌名歌词、音乐页常亮和桌面启动时自动续播。播放时可回到首页，歌词与进度在进程内同步，暂停保留当前两句，停止或换歌后清除旧歌词。云端曲目准备完成且有总时长时可拖动进度。蓝牙源不支持拖动。需要释放播放会话时，使用「设置 → 音乐 → 停止播放」。

## 首页封面和歌词

首页从当前曲目读取封面，缺少时使用同一首歌的详情图片。音乐页和首页共用 ArtworkLoader 的缩略图缓存。切歌和离开桌面时取消原图的回调。启动时若网络尚未就绪，20 秒后收到同一歌曲的播放器更新时可以再试一次，无需新的定时器。蓝牙或没有图片时使用光盘占位。

CardLyrics 根据可用宽高排版当前歌词和下一句。内置播放器给首页传递完整歌词，保留换行。仅歌词或显示区域改变时重新排版，进度更新沿用原有排版。播放位置只用于当前会话显示和拖动，不写入文件。

## 空队列和重启

0.8.2 沿用 `autoPlay` 设置和内置播放器的队列文件。选择内置音乐后，桌面进程首次启动时由 MusicResume 处理恢复。关闭续播时，后台线程流式读取本地队列中的当前歌名、歌手和封面地址。首页可能请求该封面，播放服务仍等到打开播放器或点播放时才读取完整队列。开启续播时，原服务按已保存的曲目序号播放，最多等待网络就绪 60 秒。重启后从当前曲目的开头播放。自动播放只在桌面启动时判断一次，不额外注册开机广播。

在线音源没有队列时，手动点播放会按当前平台请求心动播放或雷达模式。内置音乐沿用账号登录引导。停止、切换音源、退出账号或手动选歌会使旧响应失效。已有队列时优先继续该队列。蓝牙由手机控制。

## 心动播放和雷达模式

- 网易云参考本地云途音乐 6176b73 的实现。通过本人创建的 specialType 5 歌单和喜欢歌曲列表请求心动推荐。没有红心歌曲时提示先喜欢一首。
- QQ 使用 [GetRadarSong](https://l-1124.github.io/QQMusicApi/reference/modules/recommend/#qqmusic_api.modules.recommend.RecommendApi.get_radar_recommend) 的雷达推荐，沿用原有账号会话。按完整页读取，保留上一批最后一页的所有歌曲。使用响应和已有喜欢缓存标记红心，不为列表逐首请求喜欢状态。
- 两个平台都保留独立的私人 FM。心动和雷达共用原队列结构，用 `fm=true` 和 `pagePath=/v1/heart` 区分推荐，QQ 的 `pageOffset` 记录下一页。换一批只刷新预览，手动选中后才写入队列。每批目标取自 `fmCount`。队尾连续按下一首合并为一次续载，追加后优先移除旧历史，通常保留最近 100 首，完整保留新批次。列表以序号定位，按服务端顺序保留重复歌曲。
- 推荐时按顺序播放，原先的播放模式保持不变。退出后自动恢复。空推荐或请求失败会显示提示，不自动改播 FM。

## Android 4.4 播放兼容

- 0.7.1 用父窗口 Home 绑定和解绑播放服务。只让内嵌 Activity 发起绑定会导致 Android 4.4 的 ActivityManager 报 Bad activity token。打开歌单成功并不表示播放服务连接成功。[PageCheck](../tests/pages/README.md) 直接检查实际连接，MusicCheck 独立验证模拟播放状态。
- 音源切换由私有播放服务的 selectSource 处理，设置页以服务保存的 playbackSource 为准。点同一个音源不会打断当前歌曲。QQ 使用原值 cloud 和 queue.json，网易云使用 netease 和 queue-netease.json。蓝牙使用 bluetooth，lastCloudSource 记录上次在线音源。MusicSources 复用同一服务和请求线程池，丢弃切换前发出的请求所返回的旧数据。
- KitArm 的系统证书库缺少 DigiCert Global Root G2。音乐模块在 API 19 保留原系统和 ISRG 证书校验，补充一张来自本机 JDK 信任库的 G2 公共根证书。构建时按 [DigiCert 发布的指纹](https://knowledge.digicert.com/general-information/digicert-trusted-root-authority-certificates) 核对 DER 文件。未安装系统证书，HTTPS 仍执行证书链与域名校验。

## 集成与构建

主工程最低 Android 4.4。运行根目录的 build.ps1 会自动准备模块。需保留原始「云途音乐·QQ_0.1.0-rc.4.apk」，SHA-256 为 29F5C69B2DAF74525F2D51881BBFC6DA0BEE797BEE387F3FE3D444E6DF234849。需要 JDK 17、Android SDK Platform 30、Build Tools 34.0.0、PowerShell 7 和含 dexlib2/baksmali/smali 的 JADX 1.5.1 全依赖 JAR。默认位置为 D:\jadx\lib\jadx-gui-1.5.1-all.jar，其他位置用环境变量 JADX_JAR 指定。

单独重建模块可以执行以下命令。

    ./integrated/prepare.ps1 -Force

网易云部分已从[云途音乐 36b8c5b](https://github.com/jiangpengcheng/yuntu-music/tree/36b8c5bcf20bff1d043fe0593ee3eeaa78b58f4b) 的 Android 原生客户端适配，源文件直接随本工程提供。无需额外服务器。上游对应关系及授权见[引用说明](netease/NOTICE.md)。首次构建需要从 Maven Central 获取 bcprov-jdk15to18 1.83 和 qrcodegen 1.8.0。也可提前将这两个 JAR 放入 integrated/build/deps，文件名保留版本号。脚本会核对 SHA-256，通过 R8 仅保留用到的类，并把许可文件合并到 APK 的 res/raw/native_notices.txt。

- Integrate.java 从以上单一版本提取代码、图标、根证书和声明文件，保留 QQ 登录、歌单、搜索、FM、蓝牙音源及播放实现。该流程并未恢复遗失的 QQ 分支完整源码。
- 保留原 Java 命名空间 io.github.yuntumusic.qq。主包以私有 Activity 和 Service 承载音乐功能。Home 嵌入 MusicPage 的内容并统一处理左栏、动画和手势。播放通知也通过 Home 打开音乐。MusicAccount 供设置和音乐页共享，prepare.ps1 生成的 build/api 目录仅加入主工程编译类路径。资源 XML 固定原代码使用的图标、进度控件和根证书 ID。stubs 仅供编译，最终 DEX 中没有桩实现。
- 原悬浮歌词、悬浮卡片、相关样式编辑器、浮窗授权、独立启动入口和开机接收器已去掉。MusicFrame 使用播放器自身的进度时机，复用同一首歌的歌词请求，通过 MusicLink.publish 直接交给首页。拖动只向私有播放服务发送 seek，位置单位为毫秒。
- 音乐页与桌面使用同一进程。只打开音乐页时由页面绑定服务，销毁时解绑。播放或暂停保留会话，暂停挂起进度轮询和卡顿检查，恢复时重启。封面缓存上限从 4 MiB 减为 1 MiB，封面使用单工作线程，音乐请求线程空闲 15 秒可释放。该缓存上限不等于整个模块的内存用量。

## 无账号联调

使用同一签名的测试 APK。运行会重启桌面进程，限测试模拟器。将下面的序列号改成测试机实际值。

    ./integrated/test/build.ps1
    adb -s emulator-5576 install -r integrated/build/test/music-test.apk
    adb -s emulator-5576 shell am instrument -w -r cn.lightroad.integratedtest/.MusicCheck

如需观察首页，先选内置音乐，给测试命令增加 -e frame true 参数。检查 PLAY、PAUSE、RESUME、STOP 和最终 test=PASS。测试在合并后的播放服务里注入虚构曲目、时间标签、进度，不加载实际音频，不进行登录或在线曲目请求。仍需在有账号的车机上检查网络可用性、音源授权、音频输出、蓝牙和真实进度。

如需验证音乐页，使用下面的命令。测试从通知使用的入口进入轻途音乐页，用模拟的播放器状态检查标题、逐行歌词、播放暂停图标、拖动到进度中点和停止后的空白状态。完成后应同时看到 page=PASS 和 test=PASS。

    adb -s emulator-5576 shell am instrument -w -r -e page true cn.lightroad.integratedtest/.MusicCheck

### 音频焦点与 CS11 直连

MusicFocus 复用播放器主线程与现有进度时钟。网络音源准备好且蓝牙退出后申请 STREAM_MUSIC 持续焦点。失败后隔 200、500 毫秒分别重试。手动开始的播放会话在 Android 4.4 上可通过 forceMedia 进入兼容播放。自动续播、通话模式和关闭开关时都不会强制启动。重试绑定播放器实例与歌曲版本，暂停、停止、切源会取消。系统没有授予焦点时不伪造授权，沿用已有时钟检查语音模式。

原车多媒体可用时沿用原来的蓝牙处理。没有原车多媒体时，从手机发起播放也需要车机开启接收。MusicBluetooth 在首次取得焦点后复用已有蓝牙线程，检查对端、AVRCP 和通话状态，再请求接收（事务 16）。手机已经在播放时不发第二次播放指令。关闭连接、切换音源或有更新的控制指令时丢弃排队的请求。仅直连播放有焦点期间通过内部帧让 Home 建议系统音量键调节媒体流，暂停和切换音源恢复默认。不增加音量写入、按键拦截、权限或常驻线程。

从蓝牙切回任一在线平台时，先注销旧焦点监听器和媒体控制。蓝牙工作线程核对手机后依次尝试暂停手机、关闭接收、注销回调，最后由主线程解绑服务。暂停指令失败不会跳过关闭接收。主线程从退出开始最多等 1500 毫秒，超时仍会解绑并释放等待的播放请求。诊断页里的「已关闭接收」表示关闭指令正常返回，实际功放状态需要在车机上确认。焦点监听器按请求分开，已经失效的回调会被丢弃。

CS11 在切出蓝牙后实测返回过模式 9。仅在 API 19 上，MusicFocus 允许手动播放会话在这个值下申请焦点。蓝牙 SCO 占用、手机响铃或通话、无法读取语音状态时拒绝启动。自动播放和其他未识别的模式仍受保护。诊断窗口分别显示当前系统模式、上次申请和最近一次在线启动的判断，避免把之前的蓝牙获准误认为在线申请结果。轻途不直接更改系统音频模式。

仅在模式 9 连续拒绝三次焦点且允许兼容播放时，MusicCallCheck 才单独绑定 CS11 蓝牙服务，只读事务 13（通话占用），不注册媒体回调，不打开接收。播放前先确认空闲，播放中复用原有进度时钟和线程池，约每秒复查一次。通话占用、断连或查询超时会阻止启动或暂停播放。超时上限为 1500 毫秒。暂停、结束、换源后解绑。服务端卡住时最多占用一个任务，迟到的答复不会重新启动播放器。

以下用例仅限无账号、无队列的 Android 4.4 测试模拟器。focus 用另一真实 Android 焦点监听器测试临时中断、恢复、永久失焦和手动接管。focus-denied 在测试进程模拟系统拒绝和通话状态，检查静音 WAV 解码位置、自动续播、关闭开关和取消重试。bt-audio 使用模拟的 CS11 A2DP 服务及真实播放服务，原车多媒体不可用。测试检查接收次数、重复上报、通话拦截、手动播放、切源释放和禁止自动写音量。另见[桌面窗口测试](../tests/pages/README.md)。测试不连接真实手机、功放和物理旋钮。

    adb -s emulator-5576 shell am instrument -w -r -e check focus cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check focus-denied cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check bt-audio cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check bt-return cn.lightroad.integratedtest/.MusicCheck

0.8.2 在 2 GB、Android 4.4.2 x86 的 ModeCheck 上做了对照。测试只在应用进程模拟音频模式、厂商蓝牙及歌曲接口，没有更改系统模式或音量。0.8.1 前五轮在模式 0 下通过，第六轮模拟模式 9 切回 QQ，在线申请次数为 0，显示通话或语音占用。覆盖升级后，同一测试的四种模式 9 组合都通过。下表是两次读取原生 MediaPlayer 解码位置的结果，音频为本地静音 WAV。

| 切回平台 | 在线焦点申请 | 播放进度（毫秒） |
| --- | --- | --- |
| QQ 音乐 | 第一次获准 | 555 → 1024 |
| 网易云音乐 | 第一次获准 | 508 → 1024 |
| 网易云音乐 | 三次被拒，兼容播放 | 802 → 1234 |
| QQ 音乐 | 三次被拒，兼容播放 | 817 → 1281 |

还验证了切源时解绑、兼容播放时蓝牙通话打断、通话期间手动重试、查询断连、超时、连续重试及迟到的响应。focus-denied 另覆盖响铃、通话、语音通信、蓝牙 SCO、未知模式、模式 9 下自动续播和关闭强制播放。模拟器安装包与交付 APK 的 SHA-256 相同。尚未验证真实 CS11 厂商模式 9 的含义、车载功放输出或真实来电。

0.8.1 在 2 GB、Android 4.4.2 x86 的 ReturnCheck 上通过以上四组测试。bt-return 模拟解绑后立即拒绝请求的蓝牙服务。相同场景下，0.8.0 在首次切回 QQ 时暂停、关闭接收和注销回调均未送达。新版五轮分别验证切回 QQ、手机拒绝暂停后切入网易云、网易云和 QQ 连续三次被拒绝焦点、设置已切换但播放器仍有蓝牙连接。每轮均注入迟到的旧焦点回调，检查解绑顺序和 Android MediaPlayer 解码进度。第六轮模拟关闭接收卡住，验证等待中暂停、超时解绑、手动重试和迟到的完成通知。两平台使用模拟接口和本机静音 WAV。没有登录真实账号或使用真实 CS11 固件。

0.7.9 在 2 GB、Android 4.4.2 x86 的 MusicCheck 上完成验证。首次跑心动播放页面时，Dalvik 启动 YuntuPlayer 线程在 Process.myTid 处报栈溢出，崩溃弹窗也影响了后续触摸测试。相同环境换回 0.7.8 可复现同一错误。重启隔离机后，0.7.9 连续通过音频、蓝牙、队列、歌词、推荐和页面等 20 组测试。栈溢出根因未确认。已从模拟器取回 APK 核对 SHA-256。测试没有使用真实音乐账号、手机或车机。

### 音乐回归

以下三组测试供无账号、无播放队列、已关闭续播的空白模拟器使用。运行前先安装上面的测试 APK。

    adb -s emulator-5576 shell am instrument -w -r -e check netease cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check sources cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check media cn.lightroad.integratedtest/.MusicCheck

1. netease 使用独立模拟会话检查登录、二维码、歌单、搜索、FM、喜欢、歌词、音质、退出与 Android 4.4 接口兼容性。
2. sources 绑定实际服务，准备两份虚构队列。检查往返蓝牙、切回同一平台、过期回调、退出和队列恢复。测试结束清理虚构队列。
3. media 通过仅监听 127.0.0.1 的测试服务提供合成静音 WAV，模拟网易云返回的播放地址及歌词。检查系统 MediaPlayer 推进与暂停、桌面歌词保持。测试服务和模拟接口仅在测试 APK 中。

以下首页、冷启动及播放测试各启动单独的测试进程。仅限空白模拟器，使用本地模拟接口和合成静音 WAV。

    adb -s emulator-5576 shell am instrument -w -r -e check card -e frame true cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check radar cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check radar-home cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check radar-page cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check heart cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check heart-queue cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check heart-page -e frame true cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check radar-list -e frame true cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check restore cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check autoplay cn.lightroad.integratedtest/.MusicCheck
    adb -s emulator-5576 shell am instrument -w -r -e check auto-media cn.lightroad.integratedtest/.MusicCheck

- card 在本机回环接口提供测试 PNG，检查首页双栏、三栏的中英文换行、暂停复用和换歌清图。带 `-e frame true` 时在轻途私有 files 目录生成 card-two.png、card-three.png、card-fallback.png 三张截图。
- radar 检查 QQ 雷达请求参数、分页、异常和红心缓存。radar-home 和 radar-page 检查首页与音乐页空队列点播放、错误重试和建队。
- heart-page 和 radar-list 使用模拟响应和本地静音 WAV 检查入口、换一批、播放全部、重复项、红色心电图模式和切换 FM。带 `-e frame true` 时把应用窗口绘制结果存到私有 files 目录。
- heart-queue 检查队尾连点、跨批重复、暂停和重载、过期回调及普通模式恢复。
- heart 检查网易云空队列启动心动播放、重复点击、静音音频播放、队列保存和停止后延迟响应处理。
- restore 检查关闭续播后恢复队列第二首且不启动服务。autoplay 检查开启续播后只请求第二首一次，重新打开音乐页不会再播放。auto-media 检查桌面直接续播已保存的 FM 曲目、播放进度和暂停保留歌词。

测试环境为 2 GB、Android 4.4.2 x86 模拟器。以上测试没有连接真实心动、雷达或私人 FM 服务，手机蓝牙和 CS11 实车需单独验证。
