# 膳时记（XiangMealPlanner）项目审查报告

- 对应任务书：《现有功能优化与工程整改任务书 V1.0》阶段 A
- 审查基准：分支 `feat/phase-c-ui`，提交 `554ff5d`（相对 `main` 共 58 个文件变更，+6686 / -474）
- 审查方式：阅读代码与 Gradle 配置、核对 Room schema 与迁移、跑单元测试 / Lint / androidTest（本地模拟器与 CI）、在 `Medium_Phone_API_37.0` 模拟器上实际操作
- 说明：本报告只写代码与实测能支撑的内容；未验证的业务场景一律列为「待验证」，不冒充已完成

---

## 一、当前架构

| 层 | 位置 | 说明 |
|---|---|---|
| 入口与主题 | `MainActivity.kt`、`ui/MainScreen.kt`、`ui/theme/Theme.kt` | 单 Activity + Compose；5 个底部页签（食谱 / 名单 / 采购 / 库存 / 我的）；本轮起主题跟随系统深浅色 |
| 状态层 | `ui/viewmodel/MainViewModel.kt`（1300 行） | 仍是唯一的 ViewModel，集中了菜单、库存、采购、菜谱、AI、家庭档案等状态与动作（P3-02 待拆分） |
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
| 备份恢复 / 收藏 / 菜谱图片 / 首次使用引导 | 未实现 | — | 未做（任务书列为建议优化或 P3） |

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
| U-01 | 中 | P0-01～P0-04 虽有单测，但排菜锁定/忌口/防重、采购单位换算与手动改量保留等场景未在界面上逐条复测 | 对应 domain 文件与界面 | 阶段 D/E 前做一轮场景清单化验收 |
| U-02 | 中 | `MainViewModel` 1300 行，职责仍过度集中 | `ui/viewmodel/MainViewModel.kt` | 按任务书 P3-02 逐步抽 Repository/UseCase，不改变行为 |
| U-03 | 中 | 没有数据备份与恢复机制 | — | 阶段 D 实现导出/导入并测迁移 |
| U-04 | 中 | 没有 Release 升级安装验证；本分支未改签名，也未发版 | `app/build.gradle.kts`、`release.yml` | 阶段 D 用旧版本安装后覆盖升级实测 |
| U-05 | 低 | 2 条 `DefaultLocale` Lint 警告（字符串格式化未指定 Locale）；另 27 条为依赖版本提示 | 见 `lint-results-debug.xml` | 修复 DefaultLocale；依赖升级另行排期 |
| U-06 | 低 | 真机（50c8d454）本轮未做任何验证，通知/后台提醒只在模拟器验证 | — | 阶段 D 真机验证需用户确认后进行 |
| U-07 | 低 | 首次使用引导、菜谱收藏与图片均在任务书「建议」范围内但本轮未实现 | — | 列入 v1.2.0 规划 |

---

## 四、数据迁移风险

- 当前版本 9，迁移链：6→7（营养列可空 + 来源字段 + `pregnancyStage`，整表复制）、7→8（`pantry_items` 迁到 `pantry_lots` 批次）、8→9（`nutritionSourceTag` 列）。
- 已有 `MigrationTest`（androidTest）：v6 建库保留旧行、6→7 旧营养标「未核实」、7→8 每行库存转为批次、8→9 保留行、6→7→8 分步迁移、当前版本与导出 schema 一致；本次 androidTest 26 条全过。
- 残余风险：更低版本（<6）没有迁移测试覆盖，也没有真实旧库样本；迁移是破坏性重建单表后改名的方式，若中途断电依赖事务回滚；未做迁移前自动备份。

---

## 五、测试覆盖情况

- 单元测试：18 个测试类、244 条，0 失败 0 错误（XML 计数）。覆盖营养、排菜、采购、批次库存、补全营养规则、AI 校验、AI 库存指令、迁移规则、提醒 Worker 等。
- 仪器测试（androidTest）：26 条，0 失败（模拟器本体实测；CI 结果见整改报告）。覆盖 Dao、Room 迁移、事务回滚、补全营养更新、采购重算、提醒 Worker。
- Lint：0 error，29 warning（`GradleDependency` 16、`NewerVersionAvailable` 6、`DefaultLocale` 2、`AndroidGradlePluginVersion` 2、`OldTargetApi` 1、`ObsoleteSdkInt` 1、`UseKtx` 1）。
- 未覆盖：ViewModel 层交互逻辑、Compose UI 行为测试、提醒真机后台唤醒、备份恢复（尚无功能）。

---

## 六、后续建议

1. 先补阶段 D 的备份恢复、迁移前备份与真机升级验证，再谈发布。
2. 对 P0 业务规则做一次界面级场景验收并留档。
3. 拆分 `MainViewModel` 时保持外部行为不变，每条改动跑现有 244 条单测。
4. 低优先级：修复 2 条 DefaultLocale 警告，规划首次使用引导与收藏。
