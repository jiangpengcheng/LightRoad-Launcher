# 音乐接口 HTTPS 连通性测试

先在项目根目录运行 `./build.ps1` 生成桌面构建产物。独立测试包复用该构建的 DEX 和资源，在自己的进程和应用沙箱内运行，无需登录或停止轻途。示例使用 KitX86 的端口 5578，KitArm 的端口为 5576。

    ./tests/tls/build.ps1
    adb -s emulator-5578 install -r build/tlstest/tls-test.apk
    adb -s emulator-5578 shell am instrument -w -r -e repeat 2 cn.lightroad.tlstest/.TlsCheck
    adb -s emulator-5578 uninstall cn.lightroad.tlstest

每轮使用 APK 内实际的 `Api.tls(context)`，依次向 `u.y.qq.com`、`api.tencentmusic.com` 的 HTTPS 根路径发送 HEAD。默认重复两轮，可用 repeat 指定 1 到 10 轮。每轮共用相同的客户端证书信任配置。测试不传递账号、Cookie 或音乐参数，不读响应正文，不跟随跳转，不改系统证书或域名校验。

加上 `-e website true` 还会单独测试一次 `y.qq.com` 首页。音乐请求只在 Referer 里引用此地址，该项单独报告为 website，不计入两个接口域名的测试结果。

检查每条记录的 host、status、issuer 或 error。issuer 仅标明公开签发机构类别。HTTP 403、404、405 和重定向等有效状态码同样表明 HTTPS 已收到响应。所有请求都收到有效的 HTTP 状态才返回 test=PASS。此结果不代表登录授权、歌单查询、音频流或扬声器可用。
