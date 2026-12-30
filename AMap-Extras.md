# 轻途的高德导航补充显示

适用样本为项目里的高德车机版 9.1.0.600087。高德将地图和界面两层一起放进浮窗。轻途 0.7.3 默认在中间一栏显示导航详情，选「横屏双栏」时继续用右上角的简明卡片。高德没有逐项报告哪些图层正在显示，轻途也不会截屏识别。可按车上实际显示情况独立开关巡航路名和信号灯倒计时。

## 三栏布局

桌面仍是横向，向高德发送 `com.autonavi.plus.showmap` 时按实际像素给出左上、右下坐标。扣除快捷栏、边距和间隙后，地图使用可分配宽度的 41%，且最多占窗口高度的 88%。导航和音乐平分余下宽度。高德原包的 `FloatWindowsManage` 传递实际窗口尺寸，原生库 `libGFrame.so` 内有 `CGPortraitAdapter`。此模式保留原始 SurfaceView 和高德控件，关闭 `lr_crop`，不改设备方向或系统 DPI。地图控件和字体尺寸由高德决定。

中间栏复用 `KEY_TYPE=10001` 的有效导航帧，10 秒内未续期即清空。停止、到达、转入巡航、桌面暂停也会清除引导内容。可选字段缺失时省略对应项，不复用上一帧数据。

| 数据 | 来源 |
| --- | --- |
| 当前道路、前方道路、目的地 | `CUR_ROAD_NAME`、`NEXT_ROAD_NAME`、`endPOIName` |
| 随后路口 | `NEXT_NEXT_TURN_ICON` 和 `NEXT_NEXT_ROAD_NAME`。该高德广播中，两个距离均从车标位置起算。用 `NEXT_SEG_REMAIN_DIS` 减去 `SEG_REMAIN_DIS` 得到转向后的路段长度。未知转向、无有效距离或差值非正时省略 |
| 预计到达 | 优先使用 `ETA_TEXT` 的时分，取不到时以剩余秒数和设备时钟估算。显示为本地 24 小时时分 |
| 剩余时间和里程 | 沿用高德的显示文案，缺失时用整数秒和米换算 |
| 行程进度 | 总里程有效且剩余里程在 0 至总里程间时，绘制已行驶比例 |

## 浮窗已经能显示的内容

| 项目 | 核对依据 | 轻途处理方式 |
| --- | --- | --- |
| 车道引导、实时车速、限速、路况条 | 此前实测的 `build/travel-east.png` 可见顶部蓝色车道指示、22 km/h、底部限速 30 和右边的纵向路况条 | 保留高德绘制 |
| 路口放大、路口提醒 | `build/travel-after.png` 可见放大路口和 59 米提醒。这里的 59 是距离 | 保留高德绘制 |
| 电子眼和超速提示 | 高德原生库含 `CGCustomElectroniceyeView::onPaint` 和 `CNaviSpeedComponent::UpdateLimitCameraOverSpeedHMI`，导航与巡航都有相关组件 | 使用高德原有提醒，未单独实测测速场景 |
| 非导航时的路名 | `build/map.png` 中没有常驻当前路名。高德另有 `CCruiseInfoComponent::setVisibleRoadName`，进入巡航后有机会显示 | 轻途默认在常用地点上方用路名替换日期，重复时可关 |
| 信号灯秒数 | 高德原生库含 `GuideTrafficSignalLightManager`、`CruiseTrafficSignalLightLayer` 和倒计时逻辑。已有截图不能证实每个路口是否出现秒数 | 轻途默认关闭倒计时，浮窗没有秒数时可开启 |

上表中的本地截图来自此前 Android 11 模拟器上用真实高德 APK 和模拟定位的联调，未打入安装包。静态分析能确认高德具备相关组件，具体展示仍受定位、网络、地图数据和高德设置影响。

## 可选显示和结束操作

- **巡航路名**使用 `10001` 的 `TYPE=2` 和 `CUR_ROAD_NAME`。三栏中路名放在日期下方，双栏中路名替换日期。收到空值、无效名称或 10 秒内未刷新时隐藏路名。进入导航时切回转向卡片。
- **信号灯倒计时**只在收到有效导航帧后处理 `60073`。这份改版的 `floatapp.hougeTTS` 使用 `trafficLightStatus` 的 1 和 4 分别表示红灯和绿灯。两个阶段都读 `redLightCountDownSeconds`，不将 `greenLightLastSecond` 当作绿灯剩余时间。可对照 [NiSA 对相同广播的观察](https://github.com/ybshayu/NiSA-Launcher/blob/main/launcher/app/src/main/java/io/github/ybshayu/ns/data/DataHub.java#L101-L118)。轻途只接受 1 至 300 秒的数值。用系统单调时钟倒数，3 秒未刷新、计时结束、收到未知状态或停止导航时隐藏。不会自行切换红绿灯颜色，也不会语音提示起步。部分路口可能没有广播或存在延迟，请以现场信号灯为准。
- **结束导航**只在用户点击导航卡片上的结束按钮时，向所选高德包的 `com.autonavi.amapauto.adapter.internal.AmapAutoBroadcastReceiver` 发送 `AUTONAVI_STANDARD_BROADCAST_RECV` 和 `KEY_TYPE=10010`。本包的 `z50` 将请求交给 `s00` 的 `ReqEndNavigationModel` 或 `nativeStopGuide`。轻途等待高德发出停止、到达或巡航状态，也会在引导超时后恢复常用地点。请求发出后仍在导航时，可用地图内的退出按钮结束。

轻途复用现有前台广播接收器，无额外 GPS、网络采集或后台轮询。Android 4 上这些广播无法可靠验证发送方，仅用于界面更新。退出轻途页面后清除相关数据。

## 本地验证

在项目目录运行 `./tests/nav/test.ps1`。测试使用 JDK 编译实际的 `AmapLink.java` 和 `Turn.java`，用虚拟时间及模拟广播检查巡航切换、倒计时刷新和过期、结束请求的目标组件、暂停清理以及其他导航包的隔离。测试不会连接车机、启动高德或修改路线。
