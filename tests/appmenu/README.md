# 应用页菜单与排序测试

在无账号、无音乐队列的 Android 4.4.2 x86 模拟器运行。应用可用区域为 1280 × 672，显示至少两页应用。命令中的 emulator-5580 请换成测试机的序列号。

    ./build.ps1
    ./tests/appmenu/fixture/build.ps1
    ./tests/appmenu/build.ps1
    adb -s emulator-5580 install -r dist/LightRoad-0.8.4.apk
    adb -s emulator-5580 install -r build/appmenu/fixture.apk
    adb -s emulator-5580 install -r build/appmenu-test/menu-test.apk
    adb -s emulator-5580 shell am start -a android.settings.SETTINGS
    adb -s emulator-5580 shell am instrument -w -r cn.lightroad.menutest/cn.lightroad.home.AppMenuCheck

AppMenuCheck 使用触摸事件检查长按、返回键、点空白关闭、拖动取消、同页和跨页移动、指定位置移动、隐藏和恢复。还会核对内置音乐、管家和系统设置的菜单。结束时恢复隐藏、排序与「显示已停用」偏好。自动检查不会点击卸载和停用。

## 显示已停用与恢复确认

在同一台隔离模拟器上、卸载测试应用之前执行。以下命令需要具备 root 的 ADB shell，仅操作专用的「卸载测试」包。

    adb -s emulator-5580 shell pm disable --user 0 cn.lightroad.menufixture
    adb -s emulator-5580 shell am start -a android.settings.SETTINGS
    adb -s emulator-5580 shell am instrument -w -r -e disabled true cn.lightroad.menutest/cn.lightroad.home.AppMenuCheck
    adb -s emulator-5580 shell pm enable --user 0 cn.lightroad.menufixture

检查默认关闭、打开后定位、重新创建列表后保留开关、已停用条目去重、灰度图标、红底白色减号、排序限制和快捷应用选择范围。单击和长按均应打开恢复菜单。用例核对恢复确认框里的包名和操作，点「取消」后验证测试包仍然停用，再关闭显示开关。即使用例失败，也要运行末行命令恢复测试包。

若模拟器还允许轻途通过 su 执行操作，可在末行命令前手动验证恢复。回到应用页，打开「显示已停用」，点「卸载测试」→「恢复启用 · ROOT」，核对包名后确认。检查图标恢复正常并可打开，再用 `adb -s emulator-5580 shell pm list packages -e cn.lightroad.menufixture` 复核。

0.8.4 已在 Android 4.4.2 x86 独立模拟器验证从 0.8.3 覆盖安装，两组 AppMenuCheck 均通过。模拟器拒绝应用的 su 请求时，轻途提示未获得 root，图标保持灰度。通过模拟器的 root ADB shell 执行管家 `Action.packageState` 为测试包生成的启用命令后，[图标恢复彩色](../../dist/LightRoad-0.8.4-Screens/restored.png)，点按可启动测试应用。尚未验证实车上的 su 授权。

## 系统卸载验证

1. 从桌面进入应用页，长按「卸载测试」。确认包名是 cn.lightroad.menufixture。可先分别点「打开应用」和「应用信息」，按返回键回到桌面。点「停用应用」检查 root 提示并取消。
2. 点「卸载应用」。应直接显示系统确认页，取消后测试应用仍可使用。
3. 再次长按同一个测试应用，核对卸载目标后确认。检查图标消失、应用总数减少一个、桌面保留当前有效页。用 `adb -s emulator-5580 shell pm list packages cn.lightroad.menufixture` 复核，结果不应再列出测试包。

0.8.0 在 2 GB 隔离模拟器上从 0.7.9 覆盖安装通过。安卓原生卸载界面为 com.android.packageinstaller.UninstallerActivity，收到 ACTION_DELETE 和目标包的 package URI。取消后应用保留，确认后桌面从 24 个应用变为 23 个，整个卸载过程没有申请 root。停用只测试了确认提示和取消。
