<div align="center">

# AniClient

**为手表、低性能与老旧安卓设备打造的轻量看番神器**

集 **番剧检索 / Bangumi 资料与追番同步 / 多源自动匹配播放 / 离线缓存** 于一体的轻量级番剧客户端。

[![Version](https://img.shields.io/badge/version-beta1216-blue)](https://github.com/CoppsKaho/AniClient/releases)
[![Android](https://img.shields.io/badge/Android-4.4%2B%20(API%2019)-green)](https://github.com/CoppsKaho/AniClient)
[![Package](https://img.shields.io/badge/package-com.CoppsKaho.AniClient-orange)](https://github.com/CoppsKaho/AniClient)
[![License](https://img.shields.io/badge/license-GPL--3.0-red)](LICENSE)

**[下载最新 APK](https://github.com/CoppsKaho/AniClient/releases)** · [反馈问题](https://github.com/CoppsKaho/AniClient/issues)

</div>

---

## AniClient 是什么？

AniClient 是一款轻量的**番剧观看与追番客户端**，可以查番、看 Bangumi 评分与简介、登录 Bangumi 同步追番、看剧集吐槽、自动匹配片源播放，以及离线下载缓存。

- **软件大小**：正式版 32 位安装包约 **7.7 MB**、64 位约 **8.1 MB**，通用包（universal）约 **14 MB**，占用空间小。
- **支持的设备类型**：Android 手机、平板、智能手表（Wear OS、安卓全智能手表等）、电视盒子等安卓设备；支持触屏、实体按键与表冠操作。
- **支持的系统版本**：**Android 4.4（API 19）及以上**，ARM 32 位（armeabi-v7a）、ARM 64 位（arm64-v8a）与 x86 均可运行。

---

## 优势

- **轻量省资源**：安装包小、内存占用低，适合低内存、低性能设备。
- **老系统也能用**：最低支持 Android 4.4，老款手表、旧手机和老盒子都能安装。
- **适合小屏和手表**：支持圆屏/小屏适配、界面缩放、自定义按键映射、表冠操作、软旋屏与熄屏后台播放。
- **看番功能集中**：番剧搜索、Bangumi 资料与吐槽、追番同步、第三方片源自动匹配播放和离线下载都在一个应用里完成。

---

## 功能一览

| 类别 | 功能 |
| --- | --- |
| 番剧信息 | 番剧搜索、季度与榜单浏览、Bangumi 评分/简介/剧集列表（按真实集号显示） |
| Bangumi 账号 | 登录 Bangumi、同步追番列表、把追番状态写回 Bangumi |
| 番剧吐槽 | 详情页从右往左滑或点吐槽按钮查看 Bangumi 吐槽 |
| 播放源 | 支持 Kazumi 规则与 Animeko 订阅（`web-selector` 网页源 + `json-api` 接口源），可自行导入订阅并自动更新 |
| 播放体验 | 点剧集按优先级自动匹配片源并直接播放；`json-api` 源直连取流；支持跨季连号集数折算、弹幕加载 |
| 离线下载 | 多线程分片下载、DASH 自动合并 MP4、清晰度选择、缓存目录管理 |
| 小屏与手表操作 | 圆屏适配、界面缩放（0.25～5 倍）、自定义字体、按键映射、软旋屏、熄屏/后台播放 |
| 外观 | 默认经典黑底卡片主题，另有 6 套配色主题可换 |

---

## 适用设备与场景举例

下面按典型设备类型给出具体例子，方便你判断手里的设备适不适合装（不同 ROM 定制程度不同，欢迎实测后反馈）：

### 场景 A：安卓智能手表（抬腕追番）

- **Wear OS 手表**：如 TicWatch Pro / S 系列早期型号、旧款 Pixel Watch、出门问问旧款等（系统多为 Wear OS 2 / Android 8～9）。开启圆屏适配与「经典终端」主题后，查 Bangumi 评分、点剧集自动匹配播放、熄屏听番都很顺手。
- **国产安卓全智能手表 / 可装 APK 的大屏手表**：不少型号运行 Android 7.1 / 8.1 / 9，也有较老的 Android 5.1 / 6.0 定制表。只要 ≥ Android 4.4、能安装第三方 APK（或能连 ADB 安装），装 `armeabi-v7a` 包即可使用。
- **带实体按键或表冠的手表**：在「设置 → 按键映射」里给实体键分配播放/暂停、返回、切集，单手盲操作不用在小圆屏上点微小三连按钮。

> **手表实用搭配建议**：
>
> - 片源不要贪多：选 3～5 个响应快的源排在前面，自动匹配时不用等一堆失效源超时；
> - 屏幕太小点按吃力时，把「界面缩放」调到 1.3～1.6 倍，比戳小字体验好很多；
> - 流量/发热敏感的手表建议开「听视频」或纯音频模式熄屏追番。

### 场景 B：老旧安卓手机 / 学生备用机

- **Android 4.4～5.1 的老手机**（早期红米/荣耀入门机、老款小屏手机等）：主流视频和番剧 App 早已提示「系统版本过低无法安装」，AniClient 依然能装，用来看 Bangumi 番剧资料、查季度新番、追番同步和播片。
- **1GB～2GB 内存的入门安卓机**：把主菜单里不用的非番剧入口收起来（菜单支持「已启用 / 未启用」拖拽分区），只留番剧相关功能，干净轻快。

### 场景 C：老电视盒子、旧平板、车载安卓屏

- **Android 4.4 / 5.1 的 32 位电视盒子**：安装 `armeabi-v7a` 包，接大屏看番。盒子没有触屏时建议配蓝牙鼠标，或在按键设置中适配遥控器按键。
- **老款安卓平板**（Android 5～7，内存较小）：用大屏看 Bangumi 剧集表和吐槽很舒服，配合离线下载出门路上看。

---

## 系统与硬件要求

| 项目 | 最低要求 / 说明 |
| --- | --- |
| 操作系统 | **Android 4.4（API 19）及以上**（不支持 Android 4.3 及以下） |
| CPU 架构 | `armeabi-v7a` / `arm64-v8a` / `x86`；手表与老盒子大多选 `armeabi-v7a`，不确定选 `universal` |
| 内存（RAM） | 建议 1GB 以上，512MB 可用内存也可尝试（建议降低清晰度并使用经典黑底主题） |
| 存储空间 | 预留约 200MB 以上（不含视频缓存）；缓存位置可在设置中调整 |
| 网络 | 番剧元数据（Bangumi）与第三方源搜索需要联网；播放与缓存对带宽要求取决于所选清晰度 |

### 老旧安卓兼容性注意事项（必读）

1. **Android 4.4 上的 HTTPS 证书链**：老系统内置的根证书较旧，部分第三方视频站或 CDN 若使用新根证书（如部分 Let's Encrypt 新链）会握手失败。AniClient 对部分服务端做了补充信任锚点，但**第三方源/CDN 能否在老系统上握手成功取决于对方服务器的证书配置**，在 Android 4.4 上打不开个别源属于老系统 TLS 限制，可以换其他源使用。
2. **真机验证范围**：Android 4.4 / 5.0 的兼容性有一部分来自静态审计、依赖元数据与 lint 验证，尚未在所有老机型真机上逐档实测。手表 ROM 若裁掉了系统解码器或 View 方法，可能有特定功能受限，欢迎到 Issues 提供机型与安卓版本反馈。
3. **Bangumi 访问**：Bangumi 数据（`bgm.tv` / `api.bgm.tv`）需要你的网络环境能正常访问 Bangumi；部分网络环境下需要自行配置网络工具。

---

## 快速上手：三步开始看番

### 第一步：安装并导入片源

**公开版 AniClient 默认不预装任何第三方片源**（出于版权与合规考虑），只内置了强大的源解析引擎，第一次使用请先导入你喜欢的规则或订阅：

1. 打开 **番剧 → 番剧源管理**（或点详情页的「播放源 / 选源」入口）；
2. **最省事的导入方式（Animeko 官方订阅）**：
   - 点 **「填入官方订阅链接」** → 输入框自动填入 `https://sub.creamycake.org/v1/css1.json`；
   - 点旁边的 **「导入」** 按钮，联网下载后自动装入约 25 个源（包含网页选择器源与 `json-api` 源）；
3. 也可以手动粘贴 **Kazumi 规则链接**（http/https 或 `kazumi://` 分享链接）、其他 Animeko 订阅 URL，或从本地文件 / 剪贴板导入 JSON；
4. 导入的订阅会登记下来，每 12 小时自动检查更新一次，也可以随时点 **「更新订阅」** 手动刷新。

### 第二步：（可选）登录 Bangumi 同步追番

- 进入 **Bangumi 账号** 页登录你的 Bangumi 账号；
- 点 **「同步追番」** 把你在 Bangumi 上的追番列表拉到本机；
- 在详情页修改追番状态会自动写回 Bangumi，手机上在 Bangumi 网页/App 标的状态也能在手表上接着看。

### 第三步：点剧集直接看

- 进入番剧详情页，点想看的**集数**，AniClient 会按源优先级依次尝试「搜索 → 匹配标题 → 匹配集号 → 解析播放地址」，匹配成功直接进播放器；
- 全部自动源失败时会退回手动选源列表，你可以手动挑源搜索；
- 在番剧详情页**从右往左滑一下**，就能打开这一集的 Bangumi 吐槽页。

### 关于片源可用性的客观说明

- 源由用户自行导入，站点可用性会随时间变化。部分站点有 **Cloudflare 人机验证（403 拦截）**，纯 HTTP 引擎无法通过浏览器验证，会自动跳过换源；
- `rss` 类型的 BT 磁力订阅（如部分 Animeko `bt1.json`）本 App 不支持，导入时会忽略；
- 仅提供明文 `http://` 地址的源会受 Android 网络安全策略限制无法连接；
- 第三方站点的内容版权与合规责任由片源提供方和用户自行承担，本项目不托管、不制作任何番剧视频内容。

---

## 安装说明

1. 到 **[Releases](https://github.com/CoppsKaho/AniClient/releases)** 下载对应 APK：
   - 手表 / 老盒子 / 老 32 位手机：`app-armeabi-v7a-release.apk`
   - 64 位手机 / 平板：`app-arm64-v8a-release.apk`
   - 不确定架构：`app-universal-release.apk`
2. **包名 `com.CoppsKaho.AniClient`、独立签名**：AniClient 拥有独立的应用包名与签名证书，与原版哔哩终端、RE:哔哩终端或其它视频 App **互不冲突、可以同时安装**，登录与缓存数据互不影响，也不能直接覆盖安装其它不同包名的 App。
3. **版本号与更新**：当前首个公开内测版为 **`beta1216`**（`versionCode = 1216`）。后续内测版（如 `beta1217`）会发布到本仓库的 GitHub Releases（标为 Pre-release），App 内「检查更新」默认检查本仓库 GitHub Releases（内测通道开启）；国内直连 GitHub 较慢时可手动下载覆盖安装，同签名覆盖不会丢数据。

---

## 项目背景、关系与致谢（必读）

AniClient 是一个**以番剧观看为核心定位的独立客户端**。它的界面框架与底层播放/下载能力是在经典轻量终端项目上逐步演进而来，继承了对老安卓和小屏设备友好的基因，在此向一路走来的开源前辈致谢：

- **哔哩终端 BiliClient 2.7.0**（作者 [RobinNotBad](https://gitee.com/RobinNotBad/BiliClient)）：原版的轻量播放器、弹幕、下载与基础交互为后续衍生项目打下了基础（原项目已宣布停更）。
- **RE:哔哩终端**（[zisekongling/BiliTerminal-RE](https://github.com/zisekongling/BiliTerminal-RE)）：本仓库是它在 GitHub 上的 fork 分支，在其 Kotlin 重构、多主题、界面小屏适配与架构整理的基础上，改造并新增了 Bangumi 番剧数据、追番同步、吐槽页与 Animeko / Kazumi 双源番剧播放链。
- **规则与格式参考**：
  - [Kazumi](https://github.com/Predidit/Kazumi)（GPL-3.0）的第三方源规则格式与选源交互思路；
  - [Animeko](https://github.com/open-ani/animeko)（AGPL-3.0）公开的数据源配置格式（`web-selector` 与 `json-api`）与 6.4.1 的关键词/选择器处理规则。本仓库未打包其源码，相关引擎按公开格式规范独立实现。
- **数据来源与社区**：番剧资料与吐槽来自 **[Bangumi 番组计划](https://bgm.tv/)**，感谢 Bangumi 及其贡献者；播放能力依赖开源的 IJKPlayer / 哔哩终端播放器体系。

> **独立性声明**：AniClient 与哔哩哔哩官方、RobinNotBad 及原开发团队、RE:哔哩终端 维护团队均无官方隶属或授权关系。遇到问题请到 **[本仓库 Issues](https://github.com/CoppsKaho/AniClient/issues)** 反馈，请勿向上述原项目或官方渠道报告 AniClient 的问题。

---

## 从源码构建

- 环境：JDK 17、AGP 8.5.2、Kotlin 2.0.0、Gradle 8.14.5、`compileSdk 34`、`minSdk 19`。
- 常用命令：

```bash
# 编译普通版 Debug 包
./gradlew :app:assembleStandardDebug --no-configuration-cache --no-parallel --max-workers=2

# 运行单元测试
./gradlew :app:testStandardDebugUnitTest --no-configuration-cache

# 编译指定版本号的正式包（需先配置 local.properties 签名）
./gradlew :app:assembleRelease -PversionName=beta1216 -PversionCode=1216 \
  --no-configuration-cache --no-parallel --max-workers=2
```

- **GitHub Actions 自动发版**：向 `main` 推送形如 `beta1217` 的内测 tag（或 `YY.MM.DD-beta.N` 格式 tag），`.github/workflows/build-release.yml` 会自动跑单测、用仓库 Secrets 中的独立签名密钥构建正式包、创建预发布 Release 并上传各 ABI 分包与通用包及 MD5 校验表。签名私钥只存放在仓库 Secrets 中，不会进入代码库。

---

## 开源协议与免责声明

- 代码遵循 **GPL-3.0** 开源协议（详见 [LICENSE](LICENSE)），部分界面素材与样式沿用上游声明的许可条款。原版版权归 RobinNotBad 及原开发团队所有，后续各分支改动版权归各自贡献者所有。
- 本项目由个人维护，包含较多 AI 辅助生成（vibe coding）的代码，**不提供任何稳定性或持续可用性保证，使用风险自负**。重要数据（Bangumi 状态、登录凭证、离线缓存）请自行备份。
- 应用本身不存储、不分发番剧视频文件。第三方源解析能力仅供学习与个人使用，用户自行添加的规则/订阅所指向的内容及其版权合规问题由用户和片源提供方负责，请遵守所在地法律法规。
