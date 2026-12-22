# 光遇每日小助手

非官方的《光·遇》每日速查 App。Jetpack Compose，本地优先，无账号、无广告、不联后台。

**[下载 APK](https://github.com/119acc/sky-daily-helper/releases/latest)** · [MIT 许可](LICENSE) · [第三方归属](THIRD-PARTY-NOTICES.md)

> 桌面显示名为「光遇小助手（非官方）」。本工具与 thatgamecompany / 网易无隶属关系，未使用任何官方美术素材。所有图标、插画均为自绘。

## 它做什么

只回答四个问题，各占一个页签，术业有专攻：

- **今日**：今天要做什么——碎石结论（红/黑石、地点、场次倒计时）、四条每日任务（可勾选、点开看攻略）、季蜡/大蜡地图、老奶奶餐桌等定时提醒、一键分享速报。
- **日历**：看日子——月历一屏看清哪天红/黑石、哪天活动/复刻/季节起止；点任意一天看当日看点；四层筛选可分别开关碎石、活动、复刻、季节标记。
- **活动**：当前季节（档期/进度/先祖/兑换物）、复刻先祖（进行中/即将到来/往期）、官方活动日程。
- **通知**：官方公告（时效硬审核）、本机提醒开关（碎石/餐桌/活动起止/复刻起止）、关于。检索源移到独立页面（通知页右上角按钮进入）：内置源逐条状态 + 用户可自行添加 JSON 订阅源。

## 数据从哪来

App 端直连公开网页，字段级唯一权威源，互备降级，不做后端、不存服务器：

| 字段 | 来源 |
|---|---|
| 每日任务 + 攻略、碎石、季蜡 | skydaily 公开接口（游戏内小精灵数据）；失败退回其 GitHub 静态镜像（GuNanOvO/skydaily，MIT） |
| 大蜡烛地图、日程提醒 | 九游光遇专区每日文章 |
| 官方活动公告 | skydaily 公告历史（官方作者 + 真实发布时间硬审核） |
| 复刻先祖 | BWIKI 旅行先祖回归记录 + 官方动态预告 |
| 当前季节 | BWIKI「奇妙之旅」季节列表与季节页 |

- **备用源**：SkyDailyInfo（[oivio-up/SkyDailyInfo](https://github.com/oivio-up/SkyDailyInfo)，MIT 许可）在 skydaily 抓不到时兜底每日任务与活动。
- **源的类型不一样**：skydaily 是第三方 JSON 接口；SkyDailyInfo 是开源项目的静态 JSON；九游是门户网页内嵌 JSON（改版就会断，最脆）；BWIKI 是 MediaWiki 接口返回 wikitext（需自解析）；网易大神是站内 feed 接口（无公开文档）。App 内「逐源检索状态」每条右侧标了类型标签。

- **事实与预测分离**：碎石未来日按规则推算，用空心小标；今天与历史是实报，用实心小标；地点与场次当日公布，不编造。
- **失败如实显示**：某源没抓到就显示"暂无/未取到"，不填假数据、不塞示例内容。
- **公告硬审核**：候选/保留/过滤逐条计数，过滤无标题、无时间、超时、非官方作者、重复项。

## 隐私

- 数据全部存本机（`filesDir/cache.json`），只读缓存秒开，后台静默刷新。
- 唯一的联网是抓取上面的公开源；"检查更新"为手动触发，不后台轮询。
- 任务勾选、提醒开关、公告已读状态只存本机 SharedPreferences。
- 卸载即彻底清除，不留任何服务器端数据。

## 构建

需要 JDK 21（Android Studio JBR 亦可）与 Android SDK（platform 37）。

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
```

打公开版本包（版本号用参数覆盖，见下）：

```bash
./gradlew :app:assembleRelease \
  -PversionNameOverride=1.1.0 -PversionCodeOverride=2
```

## 版本号与升级

- 用户看到的版本号只来自 [Releases](https://github.com/119acc/sky-daily-helper/releases)；仓库里的默认 `1.0 / 1` 是开发计数，不对外。
- 应用内「通知 → 关于 → 检查更新」手动查询最新 Release：有新版会提示版本名与更新说明，点击跳转到 Release 页下载安装。
- 包名保持 `com.example.sky1111` 不变——这是为了让旧版本能被新版本直接覆盖安装（升级链路的前提）。改包名会导致用户必须卸载重装，故刻意保留。

## 技术栈

Kotlin 2.2 · Jetpack Compose（Material3）· core library desugaring（`java.time`）· 手写 JSON 编解码与缓存 · `HttpURLConnection` + `org.json` 直连公开源。minSdk 24 / targetSdk 37。

## 许可证

[LICENSE](LICENSE) 为 [MIT](LICENSE) © 2026 119acc，仅覆盖本仓库代码。
展示的数据与内容来自上表所列公开来源，版权归各来源所有，**不在 MIT 许可范围内**；第三方组件的许可见 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)（App 内「通知 → 关于 → 开源许可与数据来源」同步展示）。
