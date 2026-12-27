# moto-calendar

仿制 Motorola（联想国行）日历，Kotlin + Jetpack Compose 重写。包名 `io.github.minglaiyo.calendar`，minSdk 33。

布局思路借鉴原版（月视图 + 周条 + 下方议程联动），不搬用原包的图标、图片、黄历库等资产；农历走 Android ICU `ChineseCalendar`，事件走系统 CalendarProvider。

## 阶段进度（M 完整体验）

- [x] 阶段 0：工程骨架 + CI；主界面月视图（左右滑月）+ 周条（折叠）+ 议程联动；农历小字/节日；读取系统日历事件（圆点 + 议程列表）；回今天；深色模式
- [x] 阶段 1：事件详情 / 新建编辑（标题/时间/全天/地点/备注/重复/多提醒/颜色/日历选择/删除，走 CalendarProvider 写入；重复事件改整个系列）
- [x] 阶段 2：周视图（7 列时间轴/全天行/当前时间线）/ 年视图（12 迷你月 + 事件圆点）/ 事件搜索（标题/地点/备注）；图标换 Pixel 风（白底蓝框日历页）
- [x] 阶段 3：生日 / 纪念日 / 倒计时（公历/农历/双提醒、年龄/周年数、倒计时天数、本地存储、通知提醒、月视图橙点标记）
- [ ] 阶段 4：黄历页 / 节日页 / 节假日标记
- [ ] 阶段 5：ics 导入导出、小部件（月/周）、主题色、设置

不仿：联想账号云同步、短信行程解析、航班/天气数据、广告、动态图标。

## 构建

CI（GitHub Actions）跑单元测试 + lint + assembleDebug。仓库暂无 Gradle Wrapper jar（二进制文件无法经 push-files 推送），CI 用 setup-gradle 指定版本构建；本地构建请先 `gradle wrapper` 生成 wrapper，或直接用本机 Gradle 9.9.3。
