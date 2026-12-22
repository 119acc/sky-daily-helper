# 第三方归属

本 App「光遇小助手（非官方）」是个人非官方玩家工具，与 thatgamecompany、网易及其关联公司无隶属、合作或背书关系。

## 数据来源

本 App 仅做公开信息的读取、整理与展示，不转载原站美术素材；数据与内容的版权归各来源所有：

- **skydaily**（`skydaily.nankki.com`）——每日任务、攻略、碎石、季蜡、公告历史；线上失败时退回其开源仓库 [GuNanOvO/skydaily](https://github.com/GuNanOvO/skydaily)（MIT）`data` 分支的静态 JSON 镜像。
- **SkyDailyInfo**（`github.com/oivio-up/SkyDailyInfo`，MIT License）——每日任务与活动信息的备用源。
- **九游光遇专区**（`a.9game.cn/skygy`）——大蜡烛地图、每日日程提醒。
- **BWIKI 光·遇**（`wiki.biligame.com/sky`）——旅行先祖回归记录、奇妙之旅季节列表与季节页。
- **网易大神 / 官方动态**——官方公告、复刻先祖预告。

用户可在「检索源」页自行添加自定义数据源（JSON 订阅）：该地址与内容由用户自行提供并确认有权使用，App 不内置、不审核、不上传，相关责任由添加者自负。

## 商标与美术

- 《光·遇》（Sky: Children of the Light）及 thatgamecompany、网易的相关商标归各自所有者。
- 启动图标、页头插画、烛火标识等全部为本项目自绘，未使用官方素材。

## 开源依赖（随 APK 分发）

| 组件 | 许可 |
|---|---|
| AndroidX / Jetpack Compose（Compose、Material3、Activity、Lifecycle、Core KTX） | Apache-2.0 |
| Kotlin 标准库、kotlinx-coroutines | Apache-2.0 |
| Material Icons（`androidx.compose.material:material-icons-extended`） | Apache-2.0 |
| core library desugaring（`com.android.tools:desugar_jdk_libs`） | GPL-2.0 with the Classpath Exception |

- Apache License 2.0 全文：<https://www.apache.org/licenses/LICENSE-2.0>
- desugar_jdk_libs 许可：<https://github.com/google/desugar_jdk_libs/blob/master/LICENSE>（Classpath Exception 使 GPL 不传导到本 App 自身代码，但声明须如实写明）

## 仅构建期使用（不随 APK 分发）

- Android Gradle Plugin、R8 / D8、Kotlin 编译器 — BSD-3-Clause / Apache-2.0

## 本 App 自身代码

MIT License，见 [LICENSE](LICENSE)。**第三方数据与内容不在 MIT 许可范围内。**

以上声明同时在 App 内「通知与设置 → 关于 → 开源许可与数据来源」展示（文本源：`app/src/main/res/raw/notices.txt`）。
