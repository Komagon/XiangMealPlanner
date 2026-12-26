# 膳时记（XiangMealPlanner）项目审查报告

- 对应任务书：《现有功能优化与工程整改任务书 V1.0》阶段 A
- 当前复核日期：2026-12-26
- 当前审查基准：`main`，提交 `1de0cfa`；PR #1、PR #3 已合并
- 当前证据：代码与配置审阅；main CI `51924926652`（单测/Lint/Debug+Release 构建及 API 34 仪器测试）；GitHub CI 测试报告 XML。当前环境只有 JDK 27、没有 Android 设备，不能复跑 JDK 17 本地构建或界面/真机验证。
- 历史审计中的模拟器点验记录仅作为历史证据，不代表本轮在当前 main 上重新操作验证。未验证项不冒充已完成。

## 当前结论：尚未全部完成，不满足发布验收

| 优先级/阶段 | 当前状态 | 证据与主要缺口 |
|---|---|---|
| P0 营养计算 | **部分完成，存在高风险缺口** | 成人/儿童公式、字段可空、来源字段和测试已实现；但 71 种种子食材均未核实且含数值，仍参与营养汇总；未知提示只检查热量是否为 null，不能覆盖其它营养字段缺失或未核实状态。 |
| P0 排菜、库存、采购 | **主体实现，部分验收未完成** | 锁定/忌口、防重、批次 FEFO、过期不抵扣、采购合并等规则及测试已存在；缺少当前版本的逐项界面验收。采购页没有手动改待购数量入口，因而“手动改量保留”未实现/未验证。 |
| P1 AI 安全 | **部分完成，存在高风险缺口** | 菜谱候选可校验、库存草稿预览后确认、API Key 加密、HTTPS 限制已实现；但解析器把未知 action 默认为 ADD、缺失 grams 默认为 200 克；隐私文案称“不上传个人数据”，与 AI 请求实际发送家庭概况、忌口/口味、库存和用户请求不一致。 |
| P2 页面体验 | **部分完成** | 首页任务面板、搜索/分类、批次库存、深色模式等已有；无应用内渐进式首次使用流程，菜谱收藏/图片缺失；采购数量编辑、库存分类筛选等验收不完整，当前未重新进行界面点验。 |
| P3 工程与数据安全 | **部分完成** | PR #1 已合并；CI、Room 6→9 迁移测试、数据事务测试存在。没有应用内备份/恢复；`MainViewModel.kt` 为 1311 行单体；AI 响应解析/API Key 加密缺少针对性单测；v6 之前迁移及真实旧版升级未测。 |
| Release 与阶段 E | **不满足** | v1.1.0 已发布，但 CI 日志确认产物为 `XiangMealPlanner-v1.1.0-unsigned.apk`；未验证签名稳定性与覆盖升级。README 仍只指向 v1.0.0-preview，缺少独立测试报告（本次补齐）。 |

当前 main 的 CI 成功（256 条 JVM 单测、28 条 androidTest、0 Lint error、29 个 Lint warning；Debug/Release 构建成功）。这证明自动化检查通过，不等于任务书全部验收完成。整体判定：**部分完成，不能标记为“全部完成”或“达到发布条件”**。

---

## 一、当前架构

| 层 | 位置 | 说明 |
|---|---|---|
| 入口与主题 | `MainActivity.kt`、`ui/MainScreen.kt`、`ui/theme/Theme.kt` | 单 Activity + Compose；5 个底部页签（食谱 / 名单 / 采购 / 库存 / 我的）；本轮起主题跟随系统深浅色 |
| 状态层 | `ui/viewmodel/MainViewModel.kt`（1311 行） | 仍是唯一的 ViewModel，集中了菜单、库存、采购、菜谱、AI、家庭档案等状态与动作（P3-02 待拆分） |
| 业务规则层 | `domain/*.kt` | `NutritionCalculator`、`MealPlanGenerator`、`ProcurementEngine`、`NutritionFillRules`、`PantryLotRules`、`TomorrowRestockRules`、`HomeSummaryRules`、`AiDataRules`、`AiRecipeValidator`、`AiRecipeDraft`、`AiPantryApplier`、`MealSlotRules`、`RecipeFilters`、`ExpiryLabels` 等，大部分以纯函数实现并配单测 |
| 数据层 | `data/local/` | Room，数据库版本 9，导出 schema 6/7/8/9；表：`ingredients`、`recipes`、`recipe_ingredients`、`meal_plans`、`meal_plan_items`、`pantry_lots`、`shopping_items`、`family_members` |
| 本地配置 | `data/preferences/UserPreferences.kt`、`ApiKeyCrypto.kt` | DataStore 存偏好；API Key 用 Android Keystore 的 AES-256-GCM 加密后落盘 |
| AI | `ai/AiApiClient.kt`、`ai/AiConfig.kt` | 支持 OpenAI 兼容接口与 Ollama 预设；Base URL 必须为 http(s)，向公网发送 Key 时拒绝明文 http；仅 `localhost / 127.0.0.1 / 10.0.2.2 / 10.0.3.2` 允许 http（本地调试用） |
| 提醒 | `reminder/*` | WorkManager 周期任务 + AlarmManager 定时，提前一天提醒；`NotificationHelper` 发通知前检查 POST_NOTIFICATIONS |
| 工程 | `app/build.gradle.kts`、`.github/workflows/ci.yml`、`release.yml` | compileSdk/targetSdk 35、minSdk 26、JDK 17，versionName 1.1.0 / versionCode 2 |

---

## 二、已有功能清单

| 模块 | 现状 | 对应代码 | 本次核对结论 |
|---|---|---|---|
| 家庭成员与营养目标 | 成员档案、身高体重活动量、目标、辣度上限、饮食特征、忌口、口味与菜系偏好 | `ProfileSettingsScreen.kt`、`NutritionCalculator.kt` | 有单测（47 条）；本轮未在模拟器重走建档流程 |
| 营养计算 | BMR/每日能量、菜谱营养折算；营养字段可空，未知不再当 0 | `NutritionCalculator.kt`、`RecipeNutritionUnknownTest` | 有单测；特殊人群（儿童/孕产）改用有出处公式并保留提示；未做完整逐项复验 |
| 智能排菜 | 硬约束过滤、防重排菜、锁定/手选不覆盖、AI 采纳前校验 | `MealPlanGenerator.kt`、`MealSlotRules.kt` | 单测 36 条；本轮未在模拟器逐条验证锁定/忌口场景 |
| 冰箱库存 | 基础食材录入、批次库存（`pantry_lots`）、FEFO 消耗、过期不抵扣、临期/今天到期标注、单选批量删除 | `PantryScreen.kt`、`PantryLotRules.kt`、`Daos.kt` | 有单测与 androidTest；快捷录入入口已在模拟器点验 |
| 采购清单 | 按需求 − 可用库存 − 已购生成；本轮新增「明天需补买」提示行 | `ProcurementEngine.kt`、`TomorrowRestockRules.kt`、`ShoppingScreen.kt` | 单测 44 条 + 「明天需补买」androidTest；采购页本轮未在模拟器点验 |
| 补全营养 | 入口在菜谱详情，数值必带来源；来源标记未选默认「已核实」，可选/填写如「手动录入」；拒绝写入「未核实」等表述 | `NutritionFillDialog.kt`、`NutritionFillRules.kt` | 单测 11 条 + androidTest；上一轮模拟器验证过来源标记展示，本轮复测「上海青 80克（手动录入）」可见 |
| AI 菜谱推荐 | 生成候选、采纳前可编辑并重新校验、加入明日规划后落库 | `AiUiSections.kt`、`AiRecipeValidator.kt`、`AiRecipeDraft.kt` | 本轮模拟器用本地 mock 服务实测通过（编辑、校验报错、采纳落库） |
| AI 一句话管库存 | 解析 → 校验 → 事务执行，失败回滚，幂等防重复 | `AiPantryApplier.kt`、`AiDataRules.kt` | 单测 27 条 + androidTest 事务回滚；本轮未在模拟器复测界面 |
| 首页与今日任务 | 本轮新增今日任务面板：临期/过期提示、待买项数、去采购、快速录入库存 | `HomeSummaryRules.kt`、`MealPlanScreen.kt` | 模拟器实测面板与快捷入口可用 |
| 定时提醒 | 每日提前一天提醒、测试提醒按钮 | `ReminderScheduler.kt`、`DailyReminderWorker.kt`、`NotificationHelper.kt` | 模拟器实测：授予通知权限后测试提醒能发出通知（id 1001）；未授权时不发；真机未测 |
| 备份恢复 / 收藏 / 菜谱图片 / 首次使用引导 | Android 系统备份包含数据库；无应用内导出/导入；收藏、图片和渐进式引导未实现 | `AndroidManifest.xml`、`backup_rules.xml`、`data_extraction_rules.xml` | 系统备份不等同于用户可控的备份恢复；相关验收仍未完成 |

---

## 三、已发现问题与处理情况

严重程度：高＝影响数据或正确性；中＝影响可用性/可靠性；低＝规范或体验。

### 已修复（本分支内）

| 编号 | 级别 | 问题 | 证据文件 | 修复 |
|---|---|---|---|---|
| A-01 | 高 | 营养字段以 0 冒充未知，无法区分「0 含量」与「没有数据」 | `AppDatabase.MIGRATION_6_7`、`Entities.IngredientEntity` | 六项营养列改可空，新增 source / reference / verificationStatus / updatedAt，旧数据标「未核实」 |
| A-02 | 高 | 补全营养时重建菜谱用量会级联删除关联与采购项 | 修复提交 `809a5a1`；`NutritionFillUpdateTest` | 改为原地更新，androidTest 验证菜谱用量、库存批次、采购项均保留 |
| A-03 | 中 | 库存单一记录无法表示同食材多批次到期 | `MIGRATION_7_8`、`PantryLotDaoTest` | 数据库 v8 起改为 `pantry_lots` 批次表，FEFO 消耗、过期不抵扣 |
| A-04 | 中 | AI 推荐菜谱只能直接采纳，无法改错或发现异常 | `a9cd9e4`、`AiRecipeValidator` | 采纳前可编辑并重新校验（模拟器实测 NaN 拦截生效） |
| A-05 | 中 | 补全营养缺少来源标记展示 | `9a973f7`、`NutritionFillRules.displayTag` | 默认「已核实」，可另选/填写并在食材行展示 |
| A-06 | 中 | 今天到期但明天不够用的食材没有采购提示 | `0635393`、`TomorrowRestockRules` | 采购清单增加「明天需补买」提示行，不改变已购规则 |
| A-07 | 中 | 首页看不出今天要做什么 | `554ff5d`、`HomeSummaryRules` | 首页新增今日任务面板，与库存页共用同一套规则 |
| A-08 | 低 | 深色模式有主题参数但未接入 | `MainActivity.kt` | 跟随系统 `isSystemInDarkTheme()`；模拟器截图亮度 246.7 → 23.6 验证 |
| A-09 | 中 | CI 不构建 Release、不跑集成测试 | `.github/workflows/ci.yml` | `test` 作业补 `assembleDebug assembleRelease`；新增 `android-test` 作业跑 `connectedDebugAndroidTest` |

### 未解决或待验证

| 编号 | 级别 | 问题 | 受影响文件 | 建议 |
|---|---|---|---|---|
| U-01 | 中 | 排菜锁定/忌口/防重缺少当前版本的界面验收；采购项没有手动修改待购量的界面，无法满足/验证手动改量保留 | 对应 domain 文件与界面 | 补充界面验收；确认采购数量编辑是否纳入范围 |
| U-02 | 中 | `MainViewModel` 1311 行，职责仍过度集中 | `ui/viewmodel/MainViewModel.kt` | 按任务书 P3-02 逐步抽 Repository/UseCase，不改变行为 |
| U-03 | 中 | 仅配置 Android 系统数据库备份；没有应用内导出/导入和恢复流程，也无迁移前备份 | `AndroidManifest.xml`、备份规则 | 阶段 D 实现并测试用户可控的备份恢复 |
| U-04 | 高 | v1.1.0 已发布但为未签名 APK；没有旧版本覆盖升级验证 | `.github/workflows/release.yml`、Release `v1.1.0` | 配置并验证稳定签名后，使用真实旧版本安装包完成覆盖升级验证 |
| U-05 | 低 | 当前 CI Lint 为 0 error、29 warning：依赖/版本提示 24 条，`DefaultLocale` 2 条及其它 3 条 | main CI artifact `lint-results-debug.xml` | 评估并逐步清理警告 |
| U-06 | 低 | 真机（50c8d454）本轮未做任何验证，通知/后台提醒只在模拟器验证 | — | 阶段 D 真机验证需用户确认后进行 |
| U-07 | 中 | 应用内首次使用引导未实现；菜谱收藏与图片能力也不存在 | `ProfileSettingsScreen.kt`、`RecipeCatalogScreen.kt`、`Entities.kt` | 任务书 P2 页面验收未全通过；是否纳入本次整改按任务书范围另行确认 |

---

## 四、数据迁移风险

- 当前版本 9，迁移链：6→7（营养列可空 + 来源字段 + `pregnancyStage`，整表复制）、7→8（`pantry_items` 迁到 `pantry_lots` 批次）、8→9（`nutritionSourceTag` 列）。
- 已有 `MigrationTest`（androidTest）：v6 建库保留旧行、6→7 旧营养标「未核实」、7→8 每行库存转为批次、8→9 保留行、分步迁移及当前 schema 校验；main CI 共 28 条 androidTest 全过。
- 残余风险：更低版本（<6）没有迁移测试覆盖，也没有真实旧库样本；迁移是事务中的表重建，未做迁移前自动备份或真实旧版升级验证。

---

## 五、测试覆盖情况

- 单元测试：当前 main CI XML 共 19 个测试套件、256 条，0 失败、0 错误、0 跳过。覆盖营养、排菜、采购、批次库存、AI 规则/菜谱校验/库存应用、种子数据等。
- 仪器测试（androidTest）：当前 main CI API 34 模拟器 28 条，0 失败。覆盖 DAO、Room 迁移、事务回滚、补全营养更新、采购重算、提醒 Worker。
- Lint：0 error，29 warning（`GradleDependency` 16、`NewerVersionAvailable` 6、`DefaultLocale` 2、`AndroidGradlePluginVersion` 2、`OldTargetApi` 1、`ObsoleteSdkInt` 1、`UseKtx` 1）。
- 未覆盖：ViewModel 层交互逻辑、Compose UI 行为测试、AI HTTP/JSON 响应解析、`ApiKeyCrypto` 加密往返、低于 v6 的迁移、真实设备提醒/升级、应用内备份恢复。

---

## 六、后续建议

1. 先修正种子营养数值的可信状态/使用规则及 AI 库存解析默认值，并更正 AI 隐私告知。
2. 补应用内备份恢复、低版本迁移测试、签名 Release 与旧版覆盖升级验证。
3. 对 P0 业务规则做界面级验收并留档；补 AI 响应解析与密钥加密测试。
4. 按任务书逐步整理 `MainViewModel`；更新 README/版本说明，清理 Lint 警告。
