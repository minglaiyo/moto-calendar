# moto-calendar

仿照 Motorola（联想国行）日历的体验，用 Kotlin + Jetpack Compose 从零重写的 Android 日历。事件走系统 CalendarProvider，农历走 Android ICU `ChineseCalendar`，黄历算法本地自算。主线最新已换上 Material 3 Expressive（MD3E）视觉：大圆角、tonal 容器卡、扩展胶囊新建按钮，Material You 动态取色。

![moto-calendar 界面](docs/promo-all.svg)

- 包名：`io.github.minglaiyo.calendar`（联网版加 `.online` 后缀）
- 系统要求：Android 13（API 33）及以上，targetSdk 37（Android 17），仅 arm64-v8a
- 版本：正式版 v1.0.0 已发布（本地版 + 联网版双 APK）；MD3E 视觉、今日月相 / 中文文字时钟 / 重要日子三小部件、重复事件仅此次编辑与删除在主线最新，下一版见，v1.0.0 尚不含

## 功能

- **月 / 周条 / 议程 / 年视图**：月历左右滑切月，滑下方列表折叠成周条；年视图 2 列迷你月卡，整页左右滑切年；议程按日连续分组。全站 Predictive Back，非月视图返回先回月视图。
- **系统日程**：读取与写入 CalendarProvider，详情 / 新建 / 编辑（标题、时间、全天、地点、备注、重复、多提醒、颜色、时区、日历选择、冲突确认），重复事件编辑 / 删除可选「仅此次」或「整个系列」（仅此次借鉴 AviumCalendar 的例外事件实现，提醒不双响）；参会人只读展示；日历账号与可见性开关写回系统。第三方应用可用标准 `ACTION_INSERT` 预填新建页。
- **统一新建**：首页扩展胶囊「+ 新建」直达，页内切换日程 / 生日 / 纪念 / 倒计时 / 提醒同一流程保存；长按日期格新建预置该日。生日 / 纪念支持公历与农历、年龄与周年数、双提醒，错过自动补发。
- **黄历与节日**：再点已选中日期格进黄历，左右滑翻日；宜忌、彭祖百忌、冲煞、干支、年柱 / 日柱纳音、建除黄黑道、喜神、月相、十二时辰黄黑道。节日页含传统节日、节气、现代节日与法定假期安排，左右滑切年。
- **法定休班**：内置 2025–2027 年国务院通知数据，月历休 / 班角标；可导入新年份 JSON 数据包替换。
- **搜索与日期推算**：按标题 / 地点 / 备注搜索；日期间隔（含工作日与休息日判定）与日期加减，结果可跳回当天日程。
- **ics 与备份**：ics 导入先预览确认、UID 去重，导出含重复例外（EXDATE）与 VTIMEZONE；本地备份设置与生日 / 纪念 / 倒计时 / 独立提醒，恢复前留副本并可撤销上次恢复。
- **提醒**：系统日程提醒由本应用发通知（可关），支持稍后提醒、振动、自定义提醒音与循环响铃、自定义默认提醒分钟数。
- **小部件**：月 / 周 / 议程 / 倒数 / 黄历，支持实例级配置（显示哪些日历、背景不透明度、经典文本 / 彩色卡片模板、是否用日程自身颜色）；另有今日月相（月相图、照明 %、距下一相位天数，点击进黄历）、中文文字时钟（整分钟刷新）、重要日子（选一条生日 / 纪念 / 倒计时大字倒数）三款，借鉴 AviumUI MoonWidget（Apache-2.0）。
- **外观与设置**：MD3E 视觉（大圆角、tonal 容器卡、扩展胶囊 FAB），Material You 动态取色，夜间模式三档；农历 / 黄历 / 节日 / 周数开关、周起始、默认提醒规则等。

## 双版本

| | 本地版 `local` | 联网版 `online` |
| --- | --- | --- |
| 包名 | `io.github.minglaiyo.calendar` | `io.github.minglaiyo.calendar.online`，可与本地版并存 |
| 网络权限 | 无 | 有，只下载节假日 JSON，不上传任何数据 |
| 节假日数据 | 内置 2025–2027，覆盖最后一年 7 月起在设置提醒导入新数据包（可关闭不再提醒） | 从公开数据源 holiday-cn 每两个月自动更新一次，设置里也可手动刷新，失败保留旧数据 |

手动导入的数据优先于联网同步，同步不会覆盖手动导入。

## 与原版的差异

复刻原版的逻辑、布局、页面与弹窗，但不含联想相关服务与广告：没有联想账号云同步、短信行程解析、航班 / 天气数据、动态图标，参会人只读不支持邀请回复，不做平板横屏专项。主题色改用 Material You 动态取色，不用原版固定配色，视觉为 MD3E（大圆角、tonal 容器卡、扩展胶囊新建按钮）；回今天是顶栏「今」字圆形按钮，只在月视图出现。设置里没有对应功能的项不放假入口。

## 构建与签名

需要 JDK 17 与 Android SDK（compileSdk 37）。仓库无 Gradle Wrapper jar，用本机 Gradle 9.9.3 构建：

```bash
gradle assembleLocalRelease    # 本地版
gradle assembleOnlineRelease   # 联网版
```

正式签名经环境变量注入，无变量时不配置签名（debug 构建不受影响）：

- `RELEASE_KEYSTORE_PATH`：keystore 文件路径（PKCS12）
- `RELEASE_KEYSTORE_PASSWORD`：keystore 密码
- `RELEASE_KEY_ALIAS`：别名，默认 `release`
- `RELEASE_KEY_PASSWORD`：密钥密码

CI（GitHub Actions）跑单元测试、lint 与双 flavor 构建；Release workflow 经仓库 Secrets 注入上述签名变量。

## 许可证

本项目以 [MIT 许可证](LICENSE) 开源。项目不包含 Motorola / 联想的图标、图片、黄历库等任何资产；布局与交互思路借鉴原版，农历与黄历算法为本地实现。节假日数据来自国务院公开通知，联网版数据源为公开项目 holiday-cn。今日月相 / 中文文字时钟 / 重要日子小部件借鉴 AviumUI MoonWidget、重复事件仅此次编辑与删除借鉴 AviumCalendar，均为 Apache-2.0，相关代码保留版权与许可证声明。
