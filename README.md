# 红果短剧 TV

> 红果短剧（[hongguoduanju.com](https://hongguoduanju.com/)）的第三方 Android TV 客户端。

Kotlin + Jetpack Compose for TV · 遥控器全键位适配 · 竖屏短剧自动适配 · GPL-3.0

当前版本：**v1.0.0**

## 这是什么

红果短剧官方只有手机 App 和网页版，没有 TV 版；电视应用市场里也搜不到官方应用。

这个项目把红果网页版的数据接口和番茄 App 的播放接口拼在一起，做成一个遥控器真正能用的电视客户端。

**能看完整剧集**，不是只给试看前 5 集。

## 截图

| 推荐 | 首页 | 分类 |
|:-:|:-:|:-:|
| ![](docs/screenshots/feed.jpg) | ![](docs/screenshots/home.jpg) | ![](docs/screenshots/category.jpg) |

| 搜索 | 历史 | 我的 |
|:-:|:-:|:-:|
| ![](docs/screenshots/search.jpg) | ![](docs/screenshots/history.jpg) | ![](docs/screenshots/profile.jpg) |

| 设置 | 详情 | 播放 |
|:-:|:-:|:-:|
| ![](docs/screenshots/settings.jpg) | ![](docs/screenshots/detail.jpg) | ![](docs/screenshots/player.jpg) |

| 清晰度 / 倍速 / 选集面板 |
|:-:|
| ![](docs/screenshots/panel.jpg) |

> 实机截图（Android 13 + ExoPlayer，2560×1600 全屏）。

## 功能

**浏览**

- [x] **推荐流**：进 App 就是竖屏信息流，上下键刷剧，边看边预加载下一条
- [x] 推荐流用**本机观看历史反推题材**（看过玄幻就多推玄幻），题材翻完自动退到全分类轮换，可无限刷
- [x] 首页按板块横滑（热播短剧 / 真人剧 / 漫剧 / AI 剧），每排末尾「更多」进二级页
- [x] 二级页瀑布网格 + 滚到底自动翻页
- [x] 分类：真人剧 / 漫剧 / AI 剧 / 漫画 × 22 个题材筛选
- [x] 搜索：A-Z 遥控器键盘，**支持拼音**（输 `jianzong` 就能搜到《剑宗》），联想词 + 结果列表
- [x] 观看历史：本地保存集数与播放进度，点开直达

**播放**

- [x] **全剧集可播**（走番茄 App 通道，见下文），选集 187 集全部可选
- [x] 自动连播下一集，并预加载下一部
- [x] 竖屏短剧自动 FIT 居中，也可一键铺满
- [x] 标准 TV 播放器交互：单击左右 ±10 秒、长按连续快进退、底部进度条浮层、菜单键唤出控制条
- [x] 清晰度 / 倍速 / 选集 / 画面模式四个面板，切换时保留播放进度

**系统**

- [x] 6 Tab 电视式导航，焦点态与选中态视觉区分
- [x] 设置子页：默认清晰度 / 倍速 / 自动连播 / 控制条收起时间 / 竖屏铺满 / 缓存清理
- [x] 遥控器按键测试页：把系统实际收到的 `keyCode` 显示在屏幕上，便于适配不同遥控器
- [x] 扫码登录（红果 App 扫码，Cookie 持久化，用于同步昵称头像）

## 实现方式

不碰 App 端的签名逆向（x-gorgon / a_bogus 那套成本太高），只用两类公开接口。

### 1. 网页版数据（浏览）

| 用途 | 来源 |
| --- | --- |
| 首页 / 详情 | 网页 SSR HTML 里的 `_ROUTER_DATA`（括号配平截取后解析 JSON） |
| 分类列表 | `/category/{type}` 的 loaderData（recommendList + selectorList） |
| 搜索 | `GET /api/search/result/?aid=8662&query=关键词&page=N` |
| 搜索联想 | `GET /api/search/suggestion?aid=8662&query=关键词` |
| 扫码登录 | `/passport/web/get_qrcode` + `/passport/web/check_qrconnect`（aid=513755） |
| 账号昵称头像 | 登录态首页 SSR 里的 `pc-profile__` 菜单 |

浏览类请求走**不带 Cookie** 的独立 OkHttpClient：网页版在登录态下首页会切成另一种渲染结构，匿名请求更稳定。

### 2. 番茄 App 播放通道（全剧集）

红果与番茄小说共用同一套阅读后端，短剧在 App 侧走 player 接口：

| 步骤 | 接口与说明 |
| --- | --- |
| 全剧集列表 | `POST /novel/player/album_detail/v1/?aid=1967`，`application/x-www-form-urlencoded`，`album_id` 直接用红果的 `series_id` |
| 播放地址 | `POST /novel/player/video_model/v1/?aid=1967`，返回 `video_list` 与解密密钥 |
| 视频文件 | 返回的 mp4 为 **CENC 加密**（`encv` box），接口同时下发 key，用标准 CENC 流程解密 |

解密时一并把 HEVC 的 `general_level_idc` 修正到解码器支持的范围，兼容更多电视与盒子。
视频按 360p / 480p / 540p / 720p / 1080p 五档下发，选档优先不超过 1280 宽。

### 3. 签名服务

番茄的 `video_model` 接口需要 `feature-hash` 签名头，由社区签名服务提供：

```
# local.properties（不会被提交）
hg.signer.url=https://your-signer-host
```

也可以用环境变量 `HG_SIGNER_URL`。**仓库里没有硬编码任何服务地址**，未配置时会直接提示「未配置签名服务」。
自建方式见 [deploy/signer-compose.yml](deploy/signer-compose.yml)（镜像 `beilunyang/openhongguo-signer`）。

## 已知限制

- **依赖第三方签名服务**：服务不可用时播放不可用，可自建
- **抖音登录未接入**：红果网页版的抖音入口是 OAuth2 跳转，客户端内跑完整授权流程较复杂，目前只做红果 App 扫码
- **多设备进度同步未做**：红果网页版没有公开的观看历史接口，进度只存本机
- **接口随官方变动**：番茄与红果的接口可能随时调整，不做兼容承诺

## 构建

环境：JDK 17+、Android SDK（compileSdk 34、minSdk 21）。

```bash
# local.properties
sdk.dir=/path/to/Android/Sdk
hg.signer.url=https://your-signer-host   # 可选，不配则播放不可用

./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

装到电视三种方式：

1. **U 盘**：APK 拷到 U 盘插电视，用电视文件管理器打开安装（最省事）
2. **ADB**：电视开发者选项打开网络调试后
   ```bash
   adb connect <电视IP>:5555
   adb install -r app-debug.apk
   ```
3. **当贝远程推送**：电视上装当贝市场的「远程推送」，手机浏览器上传 APK 推过去

## 技术栈

- Kotlin + Jetpack Compose（Material 3）
- Media3 ExoPlayer，全 App 共用一个 player 实例
- OkHttp（CookieJar 做登录态持久化）
- Coil
- minSdk 21 / targetSdk 34

## 开源

本项目用到的所有开源组件、版本、许可证与致谢见 **[THIRD_PARTY.md](THIRD_PARTY.md)**。

## 免责声明

本项目仅供学习与个人使用，与北京笔墨留香科技有限公司（红果短剧）无关。

客户端只调用官方自己下发的公开接口与密钥，**不做任何绕过限制的破解**；
所有内容版权归原权利人所有，客户端不存储、不分发任何视频内容，请勿用于商业用途。

## License

[GPL-3.0](LICENSE)

为什么是 GPL 而不是 MIT：这个客户端直连番茄/红果的播放接口，还依赖社区提供的签名服务。
MIT 允许任何人拿去闭源、改名、塞广告再打包上架，出事的时候追的是这个项目本身；
GPL-3.0 要求衍生作品同样开源、同样保留许可与声明，至少能把这条链路摆在明面上。
