# 膳时记（XiangMealPlanner）

结合全国多地域饮食习惯（八大菜系 + 东北/西北/京津/云贵）、二十四节气与全人群均衡营养目标设计的原生 Android 应用（Kotlin + Jetpack Compose + Room + DataStore + WorkManager + AlarmManager）。离线优先、零服务器成本，支持按需接入自定义大模型 API 与第三方菜谱网页导入。

应用版本 v1.1.4-beta（versionCode 6，由 GitHub Actions 签名构建并发布，Pre-release；自本版起包含 V1.2 营养引擎专项整改），数据库版本 v10。

## 名称由来

- **膳（食也）**：关注一日三餐吃什么、需要哪些食材、具体怎么做。
- **时**：顺应四时节气安排饮食，记住买菜与备货时间，支持定时提醒不错过采购。
- **记**：记录家庭成员的饮食习惯与营养需求，沉淀家庭个性化菜谱与自创拿手菜。

## 应用功能模块

| 模块 | 规划定位 | 当前实现（对应页面） |
| --- | --- | --- |
| **1. 节气与应季食材** | 结合节日与二十四节气匹配应季食材 | 已实现**二十四节气**判断与应季菜谱推荐权重（**「食谱」**）；*节日食俗推荐仍在规划中* |
| **2. 营养与饮食目标** | 参考营养成分、热量与摄入目标制定饮食方案 | 基于 Mifflin-St Jeor 公式与成员饮食标签计算热量目标、份量系数与控钠/控糖约束（**「我的」**）；营养数据区分已核实、未核实参考值和未知，正式统计仅计入已核实值；菜谱详情支持「补全营养」 |
| **3. 每餐食谱推荐** | 根据食材与目标推荐每餐菜谱，实现控食与营养均衡 | 支持硬约束过滤、防重排菜、1菜简餐至3菜1汤搭配切换与锁定（**「食谱」**）；AI 推荐菜谱需校验通过，采纳前可编辑并重新校验 |
| **4. 冰箱库存管理** | 记清现有与缺口食材，科学搭配并降低过期浪费 | 批次库存（`pantry_lots`）、保鲜天数与过期不抵扣拦截、临期/「今天到期」标注、按库存调食谱、多选与一键清理（**「库存」**） |
| **5. 食谱与采购分享** | 分享每日菜单讨论规划，或发给家人按单代买 | 系统分享当餐菜单/食材与待购清单，买完勾选后事务化一键入库（**「食谱」/「采购」**） |
| **6. 自定义与导入菜谱** | 录入家庭偏好与自创拿手菜，持续丰富菜谱库 | 内置 154 道菜谱，支持手工新增/删除私房菜及第三方网页 JSON-LD/Meta 导入与站内搜索（**「名单」**） |
| **7. AI 智能助手** | 拿不定主意时提供推荐与思路辅助决策 | 支持 OpenAI 兼容 / OpenRouter / Ollama 接口，用于 AI 菜谱推荐、一句话管库存与采购建议；库存指令校验动作、数量和单位后才可进入预览确认；断网自动回退离线算法 |
| **8. 定时提醒与备货** | 防止因忙碌忘记采购，更好安排家庭活动 | `WorkManager` + `AlarmManager` 双重兜底提前一天提醒（默认 `19:00`），1 / 2 / 3 天备货天数持久化保存；「我的」页提供「立即发送测试提醒」 |

## 阶段 C 新增与改动

- **补全营养**：菜谱详情「补全营养」对话框录入每 100 克的能量、蛋白质、碳水、脂肪、膳食纤维、钠，来源与具体出处必填；数值未知保持未知，不编造。
- **营养来源标记**：不选时默认记为「已核实」；也可从固定 4 个权威来源中选一个（中国食物成分表 / 包装营养成分表 / 商家/品牌官方数据 / 第三方权威数据库）并展示所选标记；「未核实」「AI 生成」「猜测」「估计」等表述一律拒绝。历史自填的来源标记原样展示、不改写。
- **AI 推荐菜谱采纳前编辑**：可先编辑菜名、辣度、餐段、菜品类型、食材克数与做法，点「完成编辑」重新校验，校验不通过（如食材克重异常）不会写入。
- **采购「明天需补买」提示（置顶）**：今天到期、当天仍可用、但不足以覆盖明天及以后菜单需求的食材，在采购页顶部以提示行列出需补买食材与建议数量；缺口 = 明天起需求 − 明天起仍可用库存；建议补买量沿用取整规则（保质期 7 天以内按 50 克，否则按 100 克向上取整）；今天到期但明天无需求、已过期的不提示。
- **库存「今天到期」标注**：今天到期的批次使用醒目徽标，并提示「今天仍算可用，明天起不能再抵扣，请尽快用掉或补买」。
- **首页今日任务面板**：集中展示临期/今天到期/已过期批次、采购清单待买项数与「明天需补买 N 样」，可直达采购页或快速录入库存；口径与采购页、底部角标统一由 `HomeSummaryRules` 计算。
- **外观三态**：「我的 → 外观」可选「跟随系统 / 浅色 / 深色」，默认跟随系统，选择立即生效并持久化；旧数据缺省回落跟随系统。
- **修复**：补全营养后菜谱用量与采购项被级联删除的问题；`MealPlanDao` 改用非级联安全写入。

## P0 发布前落地（v1.1.3-beta）

- **备份与恢复**：设置页「备份与恢复」支持导出/导入单文件 JSON（系统文件选择器，不申请存储权限）；导入前先全量校验（版本、引用完整性、数值域），确认后 Room 事务整包覆盖、失败回滚；导入前可选先导出当前数据留底。备份不含 API Key。
- **首次使用引导**：新安装首次启动进入三步引导——建家庭成员 → 录库存（可跳过）→ 生成第一餐；老用户升级不展示，跳过或完成后不再打扰。
- **签名发布流水线**：`.github/workflows/release.yml` 在签名 Secrets 未配齐时拒绝构建（不再产出未签名包）；`build` → `publish` 通过 artifact 传递签名 APK 并校验签名；另含 `upgrade-check` 覆盖升级检查作业（模拟器内 debug 包 `install -r` 后验证数据/数据库保留）。

## D1 + D2 整改

- **营养可信度**：营养数值分为已核实、未核实参考值和完全未知；未核实历史数值保留并标明状态，不进入正式食谱与每日营养统计。部分已知数据可作为参考展示，缺失数据会明确提示；补全营养会更新核实状态、来源、出处和更新时间。
- **AI 库存安全**：缺少或不支持的 action、数量或单位会明确报错，不再猜成 ADD、200 克或克单位；ADD / UPDATE 需要合法重量数量，DELETE 需要明确动作。无效批次不会写库，保留预览确认、单次提交闸门和事务回滚。
- **数据库兼容**：该轮未修改数据库结构（版本保持 v9）；后续 V1.2 营养引擎整改已将数据库升级至 v10（`MIGRATION_9_10` 仅新增可空列，既有未核实数值不删除、不覆盖）。

## V1.2 营养引擎专项整改（第 0–8 阶段）

对照《XiangMealPlann 营养引擎专项整改技术规范（V1.0）》完成第 0–8 阶段代码整改，详情见 [前置审计](docs/V1.2_营养引擎整改前置审计.md) 与 [验收清单](docs/V1.2_营养引擎整改验收清单.md)：

- **食材营养模型与溯源（阶段 1）**：`IngredientEntity` 扩展 26 项营养素列（2 项脂肪 + 8 项矿物质 + 10 项维生素等）及 5 项溯源/口径字段（`sourceVersion`、`foodCode`、`foodState`、`ediblePortion`、`verifiedBy`）；新增 `FoodState` 枚举、`INVALID` 校验状态与 `hasSameNutritionBasis()` 口径比对；Room 数据库升级至 **v10**（`MIGRATION_9_10`）。
- **权威标准与目标计算（阶段 2）**：新增 `domain/nutrition/NutritionStandards.kt`（WS/T 578.1 成人 AMDR、膳食纤维 AI、DG 2022 饮水量基准及 16 项微量营养素目标，含 `verified` 字段区分已核实与待 2023 版 DRIs 全表复核项）；更新 `NutritionCalculator.kt`（默认成人蛋白占比 0.20 → 0.15，移除普通成人盲目 `weightKg * 1.1` 下限，增加能量平衡校验、`missingProfileHints` 与 `isEstimate = true`）。
- **菜谱营养与出成率（阶段 3）**：新增 `domain/nutrition/RecipeNutritionCalculator.kt`（`RecipeYield`、`RecipeNutritionQuality`、`CookingRetentionFactor`、可食部折算、生熟口径不一致告警、额外调味料与家庭采购估算）；`Daos.kt` 中 `RecipeWithIngredients` 新增 `nutritionQuality` 与 `calculateNutrition(...)`。
- **多标签食物结构（阶段 4）**：新增 `domain/nutrition/FoodGroupStructure.kt`（多标签 `FoodGroup`、`FoodGroupStandards`、覆盖 71 种内置种子食材的 `FoodGroupClassifier`，以及去重分层统计的日/周评价与 12/25 种食物多样性目标）。
- **排菜硬/软约束加固（阶段 5）**：修复 `MealPlanGenerator.kt` 中 `selectSpecificMeal` 绕过硬约束的问题，新增 `SelectMealStatus`、`SelectMealResult` 与 `selectSpecificMealChecked(...)`（`MainViewModel.kt` 两处调用均返回明确拒绝原因）；加入食物组软约束加分（深色蔬菜、全谷物、大豆坚果、近 6 天吃鱼不足 2 天时鱼类加分）。
- **家庭多人营养规划（阶段 6）**：新增 `domain/nutrition/FamilyNutritionPlanner.kt`（成员独立目标与份量系数、`SharedDishEntry` 单菜系数覆盖、采购合并、忌口并集，以及家庭总热量达标 `householdCaloriesOnTrack` 与全员达标 `allMembersOnTrack` 区分）。
- **评估报告与录入安全（阶段 7）**：新增 `domain/nutrition/NutritionReportEngine.kt`（5 态 `NutrientEvaluationStatus`，日报告含宏/微量与食物结构，周报告分离日均与周累计）；`AiRecipeValidator` 新增 `checkNutritionDataSafety(ingredient)`；`NutritionFillDialog.kt` 增加 `foodState` 标签与 `ediblePortion` 输入，`MainViewModel.fillIngredientNutrition(...)` 同步落库溯源字段。
- **种子食材营养核实（`SEED_DATA_VERSION = 3`）**：对照《中国食物成分表 标准版（第6版）》与国家疾控中心《食物营养成分查询平台》核实并写入 `seed_data.json`——71 种内置食材中 **67 种 `VERIFIED`**、**4 种如实保留 `UNVERIFIED`**（`30 剁辣椒`、`31 生姜大蒜`、`36 酸豆角`、`66 浏阳豆豉`）；未收录的 8 项营养素保持 `null`；`SeedDataLoader.kt` 支持老用户升级时仅原位回填未核实且未手动修改过的内置种子食材（`id < 1000`、`nutritionUpdatedAt == null`），详见 [种子食材营养核实表](docs/V1.2_种子食材营养核实表.md)。

## 技术栈与环境

- **语言与界面**：Kotlin 2.0.21 + Jetpack Compose（Material 3，Compose BOM 2024.11.00）
- **本地存储**：Room 2.6.1（KSP，`version = 10`，`exportSchema = true`）+ DataStore Preferences 1.1.1
- **后台调度**：WorkManager 2.9.1 + AlarmManager（精确闹钟权限变更监听与自动降级）
- **AI 与网络**：`HttpURLConnection` + `org.json` 零额外依赖，兼容 OpenAI 风格接口与 Ollama；网页导入自带 SSRF 防护
- **构建环境**：Gradle 8.14.5 / Android Gradle Plugin 8.13.2 / JDK 17+
- **兼容范围**：最低 Android 8.0（API 26），compileSdk / targetSdk 35

## 数据库版本与迁移

当前 `AppDatabase` 版本 v10，迁移注册在 `AppDatabase.ALL_MIGRATIONS`，迁移实测见 `androidTest` 的 `MigrationTest`：

| 迁移 | 说明 |
| --- | --- |
| 6 → 7 | `ingredients` 六项营养列改为可空（null = 未知）；新增 `nutritionSource`、`nutritionReference`、`nutritionVerificationStatus`、`nutritionUpdatedAt`；`family_members` 新增 `pregnancyStage`；旧数据统一标为「未核实 / UNVERIFIED」 |
| 7 → 8 | 库存由「一种食材一行」改为批次表 `pantry_lots`，旧行逐条迁为一条批次，数量、更新日、到期日原样保留 |
| 8 → 9 | `ingredients` 新增 `nutritionSourceTag`（补全营养时的来源标记），旧数据默认空串（即默认「已核实」） |
| 9 → 10 | `ingredients` 一次性扩展 26 项营养素列（脂肪/矿物质/维生素）及 5 项溯源/口径字段（`sourceVersion`、`foodCode`、`foodState`、`ediblePortion`、`verifiedBy`） |

已移除 `fallbackToDestructiveMigration()`；导出 schema 见 `app/schemas/`（6 / 7 / 8 / 9 / 10）。后续修改表结构时请升级版本号并补充显式 `Migration`。

## 目录结构

```text
.github/workflows/
├── ci.yml                        # push/PR 到 main：单测 + Lint + 构建 + 覆盖率；API 34 模拟器跑 androidTest
└── release.yml                   # 打 v* tag 或手动触发：校验签名 Secrets → 签名构建 → 发布 Release → 覆盖升级检查
docs/
├── V1.2_种子食材营养核实表.md      # 71 种内置种子食材核实对照表（67 VERIFIED / 4 UNVERIFIED）
├── V1.2_营养引擎整改前置审计.md    # V1.2 整改前置审计（阶段 0）
├── V1.2_营养引擎整改验收清单.md    # V1.2 整改验收清单（阶段 8）
└── audit/
    ├── PROJECT_AUDIT.md              # 项目审查报告（阶段 A）
    ├── OPTIMIZATION_REPORT.md        # 整改完成报告（阶段 E）
    └── D1_D2_REMEDIATION_REPORT.md   # 营养可信度与 AI 库存安全整改报告
app/
├── schemas/                      # Room 导出 schema（6/7/8/9/10.json）
└── src/
    ├── main/java/com/xiangmeal/planner/
    │   ├── MainActivity.kt       # 入口：按外观设置解析深浅色，申请通知权限
    │   ├── XiangMealApp.kt       # 种子加载与提醒恢复
    │   ├── di/AppContainer.kt    # 轻量手动依赖注入
    │   ├── ai/                   # AiConfig / AiApiClient（OpenAI 兼容 / Ollama）
    │   ├── data/
    │   │   ├── local/            # Entities、Daos、AppDatabase（v10）、SeedDataLoader
    │   │   ├── preferences/      # UserPreferences（DataStore）、ApiKeyCrypto（AES-256-GCM）
    │   │   └── remote/           # RecipeWebImporter（JSON-LD / Meta 导入，SSRF 防护）
    │   ├── domain/               # 纯业务规则：NutritionCalculator、NutritionFillRules、MealPlanGenerator、
    │   │   │                     # MealSlotRules、ProcurementEngine、PantryLotRules、TomorrowRestockRules、
    │   │   │                     # HomeSummaryRules、ThemeMode、AiRecipeValidator、AiRecipeDraft、
    │   │   │                     # AiPantryApplier、AiDataRules、RecipeFilters、SolarTermHelper 等
    │   │   └── nutrition/        # V1.2 营养引擎：NutritionStandards、RecipeNutritionCalculator、
    │   │                         # FoodGroupStructure、FamilyNutritionPlanner、NutritionReportEngine
    │   ├── reminder/             # WorkManager Worker、AlarmManager 调度、开机/权限变更接收器、通知助手
    │   └── ui/
    │       ├── MainScreen.kt     # 底部 5 页签：食谱 / 名单 / 采购 / 库存 / 我的
    │       ├── theme/            # Swiss 双色主题与通用组件
    │       ├── viewmodel/MainViewModel.kt
    │       └── screens/          # MealPlanScreen、RecipeCatalogScreen、ShoppingScreen、PantryScreen、
    │                             # ProfileSettingsScreen、NutritionFillDialog、AiUiSections
    ├── test/                     # JVM 单元测试（含 domain/nutrition/ 下 4 个 V1.2 新增测试类）
    └── androidTest/              # 仪器测试：迁移、事务回滚、批次库存、采购重建、补全营养、提醒 Worker、备份导入、首启闸门
```

## 构建与运行

1. **用 Android Studio 打开项目**：选择项目根目录（例如外置盘中的项目文件夹）打开，等待 Gradle Sync 完成（首次需要联网拉取依赖）；项目需要自备 `local.properties` 指向本机 Android SDK，该文件不纳入版本控制。
2. **运行到设备**：连接已开启 USB 调试的 Android 设备（或启动模拟器），点击顶部 **Run** 即可安装调试包。
3. **命令行构建**：项目根目录执行：

```bash
./gradlew assembleDebug                 # 构建调试包
./gradlew testDebugUnitTest lintDebug   # 单元测试 + Lint
./gradlew connectedDebugAndroidTest     # 连接设备/模拟器后跑仪器测试
```

> 说明：本项目 Gradle 环境下 `--rerun` 可能仍判定 UP-TO-DATE，需要强制重跑时请用 `--rerun-tasks`。

## 测试与 CI 现状

**V1.2 营养引擎整改验证结果（PR #17，`1f08bdf`，2026-12-27 GitHub Actions CI run 52080761668）：**

| 检查 | 结果 |
| --- | --- |
| JVM 单元测试 | 311 通过 / 0 失败 / 0 跳过（27 个测试类，含 V1.2 新增 `domain/nutrition/` 4 个测试类） |
| 仪器测试 androidTest | 38 通过 / 0 失败 / 0 跳过（含新增 `9 → 10` 迁移用例；本地 Medium_Phone_API_37.0 与 CI API 34 模拟器均通过） |
| Lint | `lintDebug` 0 errors / 29 warnings |
| 签名包覆盖升级（本地模拟器） | v1.1.3-beta（5）→ v1.1.4-beta（6）`install -r` 成功，冷启动正常，无崩溃（数据库自 v9 迁移至 v10） |
| GitHub Actions | `CI / test`、`CI / androidTest` 均 success |

**上一版基线（main `c94606a`，2026-12-27 GitHub Actions CI run 52062975796）：** 284 单测通过（23 个测试类）、37 androidTest 通过；`Release Android APK` 在 tag `v1.1.3-beta` 上成功构建并发布签名包。

CI（`.github/workflows/ci.yml`）在推送到 `main` 及对 `main` 的 Pull Request 上运行：`CI / test` 跑单测、Lint、debug 与未签名 release 构建及覆盖率报告；`CI / androidTest` 在 API 34 x86_64 模拟器上执行 `connectedDebugAndroidTest`。覆盖率报告可用 `./gradlew createDebugUnitTestCoverageReport` 本地生成。

## 已知限制与未完成事项

- **V1.2 微量营养素标准待复核**：`NutritionStandards.kt` 中部分微量营养素目标当前标为 `verified = false`，待对照《中国居民膳食营养素参考摄入量（2023 版）》全表逐项复核。
- **V1.2 报告页面 UI 待接入**：`NutritionReportEngine` 与 `FamilyNutritionPlanner` 已完成领域层逻辑与单测，周报告及成员独立营养报告的 Compose 界面尚未接入。
- **冷启动提示时机**：冷启动后若未触发采购重算（如点击「重算差额」或修改食谱），「明天需补买」提示在首页与采购页均不显示，需待重算后才出现；两处口径一致，目前沿用原有重算时机，是否改为进入页面自动重算待确认。
- **历史来源标记**：升级前自填的营养来源标记原样展示，尚未迁移到固定枚举。
- **真机新功能验证**：新界面在模拟器实际操作验证过；真机仍为旧版本，新版本界面尚未在真机验证。
- **D1 / D2 验证范围**：未对真实用户数据库文件执行现场升级；未连接真实模型服务做端到端网络测试。迁移、解析、校验与事务行为已由本地测试覆盖。
- **系统云备份范围**：应用内已有导出/导入备份；`backup_rules.xml` / `data_extraction_rules.xml` 仅保留 Room 数据库，排除 DataStore 与 SharedPreferences（设置项不在系统云备份内）。
- **MainViewModel 待拆分**：仍为单一 ViewModel，集中了菜单、库存、采购、菜谱、AI 与家庭档案状态。
- **Release 升级验证**：签名 Release 已由 CI 产出（当前为 v1.1.4-beta，证书 SHA-256 `5ebe791c…`）；v1.1.3-beta → v1.1.4-beta 由 Release 工作流 `upgrade-check` 在模拟器自动验证（`install -r` 后标记数据与数据库文件保留，通过）；此前 v1.1.2-beta → v1.1.3-beta 也已在模拟器实测。**真机上的覆盖升级与新功能验收仍待补。**
- **AI 与排菜**：AI 推荐尚未整体改版（输入/输出流程）；排菜暂未考虑烹饪时间与关键食材。
- **其他未做项**：传统节日食俗推荐、菜谱图片、收藏、库存批量增减与分类筛选、局域网 Ollama 明文 HTTP 放行（目前仅回环地址可用 HTTP）。

## 安全与数据保护

- **API Key 本地加密**：Android Keystore AES-256-GCM（`ApiKeyCrypto`），加密失败拒绝明文落盘；兼容旧版明文 Key 自动升级。
- **网络安全配置**：默认禁止明文 HTTP，仅放行 `localhost`、`127.0.0.1`、`10.0.2.2`、`10.0.3.2`；向公网发送 Key 时强制 HTTPS。
- **网页导入 SSRF 防护**：关闭自动重定向，逐跳校验协议并拦截回环、私网与链路本地地址，校验 `Content-Type`。
- **数据一致性**：排菜、采购清单重建、已购入库及 AI 库存指令均在 Room 事务内执行，失败回滚；不级联安全写入由 `MealPlanDao` 提供。
- **隐私**：不使用 AI 时，家庭资料、库存、偏好与自创菜谱保存在设备本地。AI 是可选功能，仅在启用并主动调用时，按功能向用户配置的模型地址发送所需内容，包括家庭概况、忌口/口味偏好、库存及用户输入；应用不经自有服务器中转。第三方服务商按其隐私政策处理请求内容，请勿输入完成任务不需要的个人信息。

## 注意事项

- **国产安卓机后台提醒**：建议在系统设置中为「膳时记」开启自启动并将省电策略设为无限制，保证提前一天提醒准时送达。
- **局域网 HTTP 版 Ollama**：默认仅回环地址允许 HTTP，真机连接局域网 Ollama 需用 HTTPS 反向代理或待后续放行方案。
- **定时提醒测试**：「立即发送测试提醒」只发通知，不改动已选备货天数与采购清单。

## 文档

- [V1.2 种子食材营养核实表（67 VERIFIED / 4 UNVERIFIED）](docs/V1.2_种子食材营养核实表.md)
- [V1.2 营养引擎整改前置审计（阶段 0）](docs/V1.2_营养引擎整改前置审计.md)
- [V1.2 营养引擎整改验收清单（阶段 8）](docs/V1.2_营养引擎整改验收清单.md)
- [项目审查报告（阶段 A）](docs/audit/PROJECT_AUDIT.md)
- [整改完成报告（阶段 E）](docs/audit/OPTIMIZATION_REPORT.md)
- [D1 + D2 营养可信度与 AI 库存安全整改报告](docs/audit/D1_D2_REMEDIATION_REPORT.md)

## 下载

- **最新测试版**：[v1.1.4-beta](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.1.4-beta)（Pre-release）— 附件 `XiangMealPlanner-v1.1.4-beta-release.apk`，GitHub Actions 签名构建，可覆盖安装 v1.1.2-beta / v1.1.3-beta（同证书）；若曾装旧签名版本（v1.1.1-beta 及更早）需先卸载旧版。数据库自 v9 迁移至 v10，保留原数据。
- **历史版本**：[v1.1.3-beta](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.1.3-beta)、[v1.1.2-beta](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.1.2-beta) — 同为新证书签名。
- **历史版本**：[v1.1.2-beta](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.1.2-beta) — 同为新证书签名。
- 后续正式版发布后会在此处更新稳定版下载链接。
