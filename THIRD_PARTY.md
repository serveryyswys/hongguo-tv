# 第三方开源组件与致谢

本项目（红果短剧 TV）在自己的代码之外，使用了下列开源项目与公开服务。
按各自许可证的要求在此列出名称、版本、许可证与用途。

---

## 一、客户端运行时依赖（打包进 APK）

| 组件 | 版本 | 许可证 | 用途 |
| --- | --- | --- | --- |
| [Kotlin](https://kotlinlang.org/) | 2.1.20 | Apache-2.0 | 开发语言与标准库 |
| [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 1.8.1 | Apache-2.0 | 异步与并发 |
| [Jetpack Compose](https://developer.android.com/jetpack/compose)（BOM） | 2024.09.03 | Apache-2.0 | 全部界面 |
| [Compose for TV](https://developer.android.com/training/tv/start/compose)（androidx.tv:tv-material） | 1.0.0 | Apache-2.0 | 电视焦点与卡片组件 |
| [AndroidX Activity](https://developer.android.com/jetpack/androidx/releases/activity)（activity-compose） | 1.9.2 | Apache-2.0 | Activity 与 Compose 桥接 |
| [AndroidX Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle)（viewmodel / runtime compose） | 2.8.6 | Apache-2.0 | 生命周期与状态管理 |
| [Media3 ExoPlayer](https://github.com/androidx/media)（exoplayer / ui / hls / datasource-okhttp） | 1.4.1 | Apache-2.0 | 播放内核 |
| [OkHttp](https://square.github.io/okhttp/) | 4.12.0 | Apache-2.0 | HTTP 客户端、Cookie 持久化 |
| [jsoup](https://jsoup.org/) | 1.18.1 | MIT | HTML 解析 |
| [Coil](https://coil-kt.github.io/coil/)（coil-compose） | 2.7.0 | Apache-2.0 | 海报图加载 |

## 二、服务端组件

| 组件 | 许可证 | 用途 |
| --- | --- | --- |
| [beilunyang/openhongguo-signer](https://github.com/beilunyang/openhongguo) | 见上游仓库 | 生成番茄播放接口所需的 `feature-hash` 签名头 |

本项目**不内置**该服务，也没有硬编码任何服务地址：通过 `local.properties` 的 `hg.signer.url`
或环境变量 `HG_SIGNER_URL` 在构建期注入。自建方式见 [deploy/signer-compose.yml](deploy/signer-compose.yml)。

## 三、构建与开发工具（不打包进 APK）

| 工具 | 版本 | 许可证 | 用途 |
| --- | --- | --- | --- |
| [Android Gradle Plugin](https://developer.android.com/build) | 8.13.0 | Apache-2.0 | 构建 |
| [Gradle](https://gradle.org/) | 9.2.1 | Apache-2.0 | 构建 |
| [OpenJDK](https://openjdk.org/) | 17 | GPL-2.0 with Classpath Exception | 编译与运行 |
| [jadx](https://github.com/skylot/jadx) | 1.5.7 | Apache-2.0 | 核对官方 App 的接口形态（仅开发期静态分析） |
| [Python](https://www.python.org/) + [Pillow](https://python-pillow.org/) | — | PSF-2.0 / HPND | 截图批处理与文档配图 |

## 四、数据与公开服务

| 来源 | 说明 |
| --- | --- |
| [红果短剧网页版](https://hongguoduanju.com/) | 首页 / 分类 / 搜索 / 详情等公开页面与公开 API |
| 番茄小说播放接口 | 官方下发的公开播放接口（含剧集列表、播放地址与解密密钥） |
| 字节跳动 passport | 扫码登录所用的公开授权流程 |

这些接口与页面均由其权利人所有，本项目只做客户端侧的调用与展示，**不存储、不分发任何视频内容**。

## 五、致谢

- 感谢 [@beilunyang](https://github.com/beilunyang) 提供开源的签名服务实现，让社区客户端有了可自建的播放通道。
- 感谢 Compose for TV、Media3、OkHttp、Coil、jsoup 等项目的维护者。
- 感谢所有在 issue 里反馈遥控器键码、播放异常的使用者。

本项目自身以 [GPL-3.0](LICENSE) 发布。
