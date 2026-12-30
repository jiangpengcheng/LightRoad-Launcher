# 收藏功能测试

在项目根目录运行。测试数据均为虚构标签，脚本不会连接设备。

## 主机测试

使用 JDK 17 编译项目的 `Favorites.java` 和 `mock` 下的内存替身，不需要 Android SDK。

```powershell
& .\tests\favorites\test.ps1
```

测试覆盖查询目标、字段校验、空列表、错误包名、拒绝访问、无效坐标、100 条上限、超时和取消后重试。模拟接收端检查普通收藏的导航参数以及家和公司的类型映射。主机测试不会发送 Android 广播。

## 模拟器界面测试

沿用桌面构建的 `build/code.jar` 和测试签名 `local.jks`。需要在测试模拟器上安装同一版本、同一签名的轻途桌面。无需安装地图应用。测试包独立构建，不会编译桌面。

```powershell
& .\tests\favorites\build.ps1
adb install -r .\tests\favorites\build\ui\favorites-test.apk
adb shell am instrument -w -r cn.lightroad.favoritestest/cn.lightroad.home.FavoritesCheck
```

测试将 7 个虚构地点传给 `Home.favoriteResult`，检查每页行数、上下页、取消导航确认、关闭与忽略过期结果。测试只点击取消。输出包含 `test=PASS` 即为通过。

如需手动截图，在组件名前添加 `-e frame true`。测试在 `FAVORITES_FRAME` 和 `FAVORITES_CONFIRM` 两个阶段各停留 5 秒。

这两组测试无法确认真实车机上的高德版本是否返回收藏数据或执行导航。
