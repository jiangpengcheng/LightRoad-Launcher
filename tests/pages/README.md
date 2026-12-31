# 页面测试

仅在装有轻途 0.8.5 的测试模拟器运行。画面按 1280×672 可用区域验证，保持系统动画开启，关闭「桌面启动时自动续播」，不要在正在播放时执行。测试会重启轻途进程，因此先让系统设置处在前台。序列号按实际 AVD 调整。

    ./build.ps1
    ./tests/pages/build.ps1
    adb -s emulator-5576 install -r dist/LightRoad-0.8.5.apk
    adb -s emulator-5576 install -r build/pagetest/page-test.apk
    adb -s emulator-5576 shell am start -W -a android.settings.SETTINGS
    adb -s emulator-5576 shell am instrument -w -r cn.lightroad.pagetest/cn.lightroad.home.PageCheck
    adb -s emulator-5576 uninstall cn.lightroad.pagetest

检查最后的 test=PASS。加上 -e frame true 可在设置、音乐和管家页多停留几秒。测试使用真实页面和触摸事件，检查音乐页实际连接播放服务、音源选择仅出现在设置中、同一窗口、左栏位置、入场位移、跟手右滑、短滑回弹、纵向滚动与进度条手势隔离、从应用页进入再回首页、系统返回、快速连续切换及回收页面。测试检查桌面提供给高德的显示范围，外部地图是否实际显示需要另外实测。

在音乐、设置和管家页，测试会检查左栏最下方显示小房子图标。测试还会从应用页打开管家，轻点小房子，确认一次就能回到首页并释放管家页面。三个内置页面均保留右滑返回测试。

在没有账号和队列的空白模拟器上，测试命令可增加 `-e sources true`。这个模式会点击设置中的三个音源，检查选中状态、平台账号入口和蓝牙选项，再选回原音源。正常会输出 `stage=SOURCES`。

不登录账号、不配对蓝牙设备、不使用 root。在线播放、蓝牙设备、外部高德和低配硬件上的动画流畅性需另行验证。

带 `-e sources true` 时检查 Android 4.4 在线音源的强制播放开关和音频诊断入口，并注入蓝牙直连状态帧，检查播放期间主窗口建议使用媒体流，暂停或切换音源后恢复默认。不发送音量键，不调节模拟器音量。

在无账号模拟器上可增加 `-e theme true`。自动主题测试在应用进程内注入高德状态和合成位置，覆盖手动选择、无效位置、模拟导航、真实导航与巡航所用的字段、系统回退、主题优先级，以及音乐页换色时的服务连接。测试还会在管家打开「仅第三方」筛选，保持页面打开，检查日夜切换时标题颜色与左栏同步、筛选保持选中。结束时恢复主题偏好。正常输出 AUTO_THEME、MUSIC_THEME、MANAGER_DAY、MANAGER_NIGHT 和最终结果。

离线日照计算测试使用 JDK 17，可在项目根目录执行。

    javac --release 8 -encoding UTF-8 -d build/sun-check src/cn/lightroad/home/Sunlight.java tests/SunlightTest.java
    java -cp build/sun-check cn.lightroad.home.SunlightTest
