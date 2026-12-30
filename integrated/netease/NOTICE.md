# 轻途内置的网易云音乐模块

轻途采用[云途音乐 36b8c5b](https://github.com/jiangpengcheng/yuntu-music/tree/36b8c5bcf20bff1d043fe0593ee3eeaa78b58f4b) 的原生直连客户端，心动播放接口、列表与队列逻辑参考本地云途音乐 6176b7399812f2811ae126398440b933718e4380，沿用 [Apache 2.0 授权](LICENSE)。本目录的 [第三方许可](native_notices.txt) 保留协议移植和依赖的授权声明。

| 上游源码 | 轻途文件 | 适配内容 |
| --- | --- | --- |
| NativeApi.java | ../src/MusicNetApi.java | 区分网易云和 QQ 的会话。扫码窗口关闭或刷新时废弃旧请求。二维码交给 MusicQr 绘制。 |
| NativeTransport.java | ../src/MusicNetTransport.java | 复用已有 TLS 设置和重试逻辑。移除调试日志，保留证书和主机名校验。 |
| NativeCrypto.java | ../src/MusicNetCrypto.java | 调整包名和类名，沿用上游协议与轻量加密库。 |
| NativeTest.java | ../test/NetApiCheck.java | 使用模拟响应和专用测试存储验证接口。 |

客户端使用 [API Enhanced 4.40.1](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced) 的协议移植、[Bouncy Castle 1.83](https://github.com/bcgit/bc-java/tree/r1rv83) 和 [Nayuki QR Code generator 1.8.0](https://www.nayuki.io/page/qr-code-generator-library)。各自授权见上方第三方许可。ISRG Root X1 沿用原音乐模块的公共根证书。

轻途是独立客户端。网易云音乐及相关商标归各自权利人所有。歌曲可用性、试听范围和实际音质以服务端基于账号权限返回的结果为准。
