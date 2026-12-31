# 轻途集成回归

仅在独立的 KitArm 测试模拟器执行，使用已完成启动的 Android 4.4.2、1280×720、底栏 48 像素、已装高德并选为导航应用、可启动入口超过 15 个的环境。测试会重启目标进程，请勿在有真实播放、导航或管家操作的过程中运行。无需申请 root 或通知使用权。

```powershell
./build.ps1
./tests/unified/build.ps1
./integrated/test/build.ps1
adb -s emulator-5576 install -r dist/LightRoad-0.8.5.apk
adb -s emulator-5576 install -r build/unifiedtest/unified-test.apk
adb -s emulator-5576 install -r integrated/build/test/music-test.apk
adb -s emulator-5576 shell am start -W -a android.settings.SETTINGS
adb -s emulator-5576 shell am instrument -w -r cn.lightroad.integratedtest/.MusicCheck
adb -s emulator-5576 shell am start -W -a android.settings.SETTINGS
adb -s emulator-5576 shell am instrument -w -r cn.lightroad.unifiedtest/cn.lightroad.home.UnifiedCheck
```

先在系统设置前台启动测试，避免系统在测试进程重启时同时拉起默认 HOME，干扰 singleTask 页的创建。两项测试均应得到 test=PASS 与 INSTRUMENTATION_CODE: -1。传入 `-e frame true` 可让每个阶段停留 3.7 秒供截图。

UnifiedCheck 使用应用内部的手势、页面、壁纸处理器、歌词回调与高德接收器。长按首页四宫格检查地图展开与还原。地图左下角的透明按钮和旁边的地图触摸区域由 [Android 4.4 浮窗测试](../Smoke-Android19.ps1) 单独验证。导航和歌词内容来自合成输入。只在尚无壁纸时写入测试色块并在测试中清理，应用排序和导航选项在 finally 中复原。测试中途请避免终止进程。MusicCheck 使用包内实际播放服务对象和虚构的队列、进度及时间标签，不请求歌曲或播放音频。真实高德导航、管家刷新和音乐账号页面需单独核对。

0.7.1 另有[页面手势与进入退出测试](../pages/README.md)和[音乐页合成曲目测试](../../integrated/README.md)。
