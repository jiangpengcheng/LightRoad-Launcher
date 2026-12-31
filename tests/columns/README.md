# 三栏回归测试

使用独立 Android 4.4.2 模拟器，安装项目原有的支持浮窗的高德 9.1 和当前轻途桌面。先让高德完成初始化。保持内置音乐处于停止状态，勿在车机或个人账号上运行测试。以下序列号按实际模拟器替换。

在项目根目录执行以下命令。

    ./build.ps1
    ./tests/nav/test.ps1
    ./tests/columns/build.ps1
    adb -s emulator-5586 install -r dist/LightRoad-0.8.5.apk
    adb -s emulator-5586 install -r tests/columns/build/columns-test.apk

巡航测试会切换首页布局并在结束时恢复原偏好。检查竖屏地图与侧栏边界、常用地点、收藏与音乐触摸范围、歌词保留、进度条和横屏双栏。它使用合成的歌曲信息和两行测试文字，未连接音乐平台或播放音频。

巡航测试还会检查首页和应用页的四个快捷应用、设置键和底部按钮的触摸位置，点底部按钮往返两页。音乐、管家和设置页的主页按钮由 [PageCheck](../pages/README.md) 验证。第四个快捷应用应与已保存的选择一致，未设置时应为轻途管家。测试不修改快捷应用，也不启动它们。

    adb -s emulator-5586 shell am instrument -w -r -e frame true cn.lightroad.columnstest/cn.lightroad.home.ColumnsCheck

导航测试需要先选「竖屏三栏」，再让高德进入导航。仪器测试仅读取前两个路口的广播距离，检查转向卡和「结束」触摸位置，不点击该按钮，也不改变路线。

    adb -s emulator-5586 shell am instrument -w -r -e frame true -e guiding true cn.lightroad.columnstest/cn.lightroad.home.ColumnsCheck

两项测试都应输出 `PASS`。带 `-e frame true` 时，收到 `COLUMNS_MUSIC` 后停留 8 秒供截图。测试类和合成曲目信息不包含在桌面 APK 中。

验证地图圆角时，请关闭静态壁纸，允许轻途显示悬浮窗，等高德地图显示后分别保存三栏、双栏和展开状态的原始 PNG 截图。下列示例使用 1280×720 屏幕，扣除系统导航栏后可用高度为 672。脚本会检查四角的背景、弧线过渡和地图内侧像素。

    ./tests/Check-MapCorners.ps1 three.png -Height 672 -Layout three
    ./tests/Check-MapCorners.ps1 two.png -Height 672 -Layout two
    ./tests/Check-MapCorners.ps1 expanded.png -Height 672 -Layout expanded

该版本高德以相对车标的距离上报两个路口，测试地点的原始值为 20 和 158，地图显示首个转向 20 米、随后 138 米。对应的差值和无效输入也由 `TurnTest` 和 `NavTest` 覆盖。
