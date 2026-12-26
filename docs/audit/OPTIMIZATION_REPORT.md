# 膳时记（XiangMealPlanner）整改阶段报告与当前状态复核

- 对应任务书：《现有功能优化与工程整改任务书 V1.0》阶段 E
- 历史整改基准：`feat/phase-c-ui`，PR #3；原基线 `main`=`81609d5`
- 当前复核基准：`main`=`1de0cfa`；PR #3 已于 2026-12-26 合并
- 报告更新日期：2026-12-26

## 当前状态复核（优先于下方历史阶段记录）

任务书并未全部完成，当前不满足发布验收。main CI `51924926652` 成功：256 条 JVM 单测、28 条 API 34 仪器测试、Lint 0 error/29 warning，Debug 与 Release 构建通过；本次环境没有 JDK 17 或连接的 Android 设备，未能本地复跑构建或界面/真机验收。测试细节见 `docs/audit/TEST_REPORT.md`。

仍需处理的关键事项：

1. **营养可信度**：71 种种子食材没有已核实来源但都带数值；营养汇总仍将这些数值作为有效输入，未知提示也只依据热量是否为 null。
2. **AI 校验与隐私告知**：库存解析把不识别的操作默认为 ADD、缺失数量默认为 200 克；隐私文案称不上传个人数据，但 AI 请求会发送家庭概况、忌口/口味、库存及用户输入。
3. **数据与发布安全**：无应用内备份/恢复；v1.1.0 Release 工作流实际产出未签名 APK；没有旧版本覆盖升级验证。
4. **工程与体验验收**：`MainViewModel.kt` 仍为 1311 行；缺 AI HTTP/JSON 解析和 API Key 加密单测、v6 之前迁移验证、真机/当前版本界面验收；README 仍只指向 v1.0.0-preview。

本报告余下部分记录的是 PR #3 所含整改及其当时测试/模拟器证据，不能视作当前分支所有验收项已完成。

---

## 一、本次已完成的修改

### 提交列表（`origin/main..feat/phase-c-ui`）

| 提交 | 内容 |
|---|---|
| `e3c4a67` | 营养计算 P0-01：营养字段可空并标注来源；儿童/孕妇改用有出处公式 |
| `b8cf9d5` | 智能排菜 P0-02：硬约束复查与留空原因提示，手选菜/AI 采纳不覆盖已有菜 |
| `25766e2` | 库存批次模型 P0-03：数据库 v7→v8，`pantry_items` 迁为 `pantry_lots` |
| `a3b41a1` | 采购计算 P0-04：多菜合并、人数、多批次抵扣、已购不重复计入的测试与修正 |
| `a82db26` | AI 数据校验：库存指令幂等执行、名称/单位规范化、菜谱采纳前校验 |
| `16c4022` | 阶段 C-1：库存页「今天到期」醒目标注（规则不变） |
| `a9cd9e4` | 阶段 C-2：AI 推荐菜谱采纳前可编辑并重新校验 |
| `ec45d3f` | 阶段 C-3：「补全营养」入口（数值必带来源，未知保持未知） |
| `9a973f7` | 补全营养来源标记：不选默认「已核实」，另选则记录并展示 |
| `0635393` | 采购清单新增「明天需补买」提示行 |
| `809a5a1` | 修复补全营养后菜谱用量与采购项被级联删除 |
| `554ff5d` | 任务书 V1.0 整改：首页今日任务面板、暗色跟随系统、CI 补 Release 构建与集成测试作业 |
| 本文档提交 | 新增 `docs/audit/PROJECT_AUDIT.md` 与 `docs/audit/OPTIMIZATION_REPORT.md` |

### 关键逻辑变化

- **营养可信度**：六项营养列由 NOT NULL 改可空（null = 未知）；旧数据迁移时标「未核实」；补全营养必须填来源与出处，来源标记默认「已核实」、可选「手动录入」等；拒绝写入未核实/AI 生成/猜测类标记。
- **批次库存**：同一种食材可存多个批次（到期日不同），消耗按 FEFO，过期批次不参与抵扣，库存不会变负。
- **采购清单**：待买量＝需求 − 可用库存 − 已购；新增「明天需补买」提示行：仅列出「今天到期、当天仍可用、但不足以覆盖明天及以后需求」的食材，不改变已购规则，不改变原列表。
- **AI 安全**：库存指令解析后由本地业务层校验并事务执行，重复提交不重复增加，失败整体回滚；AI 推荐菜谱采纳前可编辑（菜名/辣度/餐段/食材克重/做法），克重缺失或异常时拒绝采纳。
- **首页与体验**：首页新增今日任务面板（临期/过期、待买项数、去采购、快速录入库存），规则抽到 `HomeSummaryRules` 与库存页共用；主题跟随系统深浅色。

### 数据库变化

| 版本 | 迁移 | 内容 |
|---|---|---|
| 7 | `MIGRATION_6_7` | 营养列改可空；新增相关来源/核实/更新时间列；成员表新增 `pregnancyStage` |
| 8 | `MIGRATION_7_8` | `pantry_items` → `pantry_lots` 批次表 |
| 9 | `MIGRATION_8_9` | `ingredients` 新增 `nutritionSourceTag` |

导出 schema：`app/schemas/.../6.json`～`9.json`。迁移保留旧行，不删除用户数据。

---

## 二、修改文件列表

见 `git diff --stat 81609d5..554ff5d`（共 58 个文件，+6686 / -474）。主要：

- 业务规则：`domain/NutritionCalculator.kt`、`MealPlanGenerator.kt`、`ProcurementEngine.kt`、`PantryLotRules.kt`、`NutritionFillRules.kt`、`TomorrowRestockRules.kt`、`HomeSummaryRules.kt`、`AiDataRules.kt`、`AiRecipeValidator.kt`、`AiRecipeDraft.kt`、`AiPantryApplier.kt` 等
- 数据：`data/local/AppDatabase.kt`、`entity/Entities.kt`、`dao/Daos.kt`、迁移 6→7 / 7→8 / 8→9
- 界面：`MainActivity.kt`、`ui/MainScreen.kt`、`ui/screens/MealPlanScreen.kt`、`PantryScreen.kt`、`RecipeCatalogScreen.kt`、`NutritionFillDialog.kt`、`ShoppingScreen.kt`、`ProfileSettingsScreen.kt`、`ui/theme/Theme.kt`
- 工程：`.github/workflows/ci.yml`，以及 `app/src/test` 与 `app/src/androidTest` 下新增/扩展的测试

---

## 三、测试结果

### 本地

| 项 | 结果 |
|---|---|
| `./gradlew testDebugUnitTest lintDebug --rerun` | 成功；18 个测试类、244 条单测，0 失败 0 错误 |
| Lint | 0 error，29 warning（依赖版本提示 24 条，`DefaultLocale` 2 条，`OldTargetApi`/`ObsoleteSdkInt`/`UseKtx` 各 1 条） |
| `assembleDebug assembleRelease` | 成功，产出未签名 Release 包 |
| 模拟器 androidTest（Medium_Phone_API_37.0） | 26 条，0 失败 |

### CI

- 提交 `554ff5d`：CI 运行 `51915065218`，**success**
  - `CI / test`：单测 + Lint + debug/release 构建（含 `assembleRelease`）全部通过
  - `CI / androidTest`：新增作业，在 API 34 模拟器上运行 `connectedDebugAndroidTest`，日志「Starting 26 tests on emulator-5554 - 14」「Finished 26 tests」，BUILD SUCCESSFUL
- 推送方式：仅在单条命令里用 `git -c http.proxy= -c https.proxy=` 绕过失效代理，未修改全局 git 配置

### 模拟器实际操作验证（`emulator-5554`，真机 50c8d454 未触碰）

| 场景 | 结果 |
|---|---|
| 首页今日任务面板 | 显示「冰箱暂无临期或过期食材」「采购清单待买 20 项」等，点「快速录入库存」弹出添加库存对话框 |
| AI 推荐菜谱采纳前编辑 | 用本地 mock 服务生成 2 道推荐菜；进入编辑态改名，清空番茄克数后点完成提示「不能采纳：食材克重异常：番茄NaN」；恢复后加入明日规划，数据库写入新菜谱与明日菜单项 |
| 菜谱食材行来源标记展示 | 名单页展开「番茄鸡蛋清汤米粉」，食材行显示「上海青 80克（手动录入）」 |
| 暗色模式 | 切换系统深色模式后应用未重建即变暗，截图平均亮度 246.7 → 23.6，背景像素由 (255,255,255) 变为 (10,10,11)，切回后恢复 248.7 |
| 通知权限与测试提醒 | 未授权时点「立即发送一条测试提醒」无通知发出（代码检查未授权直接返回）；在模拟器上授权 POST_NOTIFICATIONS 后同按钮发出通知（NotificationRecord id=1001） |

---

## 四、未完成事项

1. **备份恢复**（P3-03）：Android 系统备份包含数据库，但尚无应用内数据导出/导入，也没有迁移前自动备份。
2. **MainViewModel 拆分**（P3-02）：仍为 1300 行集中式 ViewModel。
3. **Release 升级验证**（P3-04）：未做旧版本安装→覆盖升级实测。v1.1.0 已发布，但 CI 日志显示为未签名 APK；尚未验证稳定签名。
4. **真机验证**：50c8d454 本轮未安装调试包、未验证通知与后台提醒。
5. **界面级场景验收**：P0-02 排菜锁定/忌口/防重、P0-04 采购单位换算与手动改量等只有单测，未在界面逐条复测。
6. **首次使用引导、菜谱收藏与图片**：任务书列为建议优化，本轮未实现。
7. **`docs/audit/TEST_REPORT.md`**：本次复核已补充独立测试报告；历史整改当时未单独成文。
8. **README / 版本说明**：未随本轮改动更新。

---

## 五、已知问题与后续风险

- 2 条 `DefaultLocale` Lint 警告未修。
- 低于 v6 的数据库没有迁移测试与真实样本，若存在更老版本用户库有升级风险。
- 批次表迁移是重建单表后改名，依赖 Room 事务；未测极端断电场景。
- AI Base URL 对 `localhost / 127.0.0.1 / 10.0.2.2 / 10.0.3.2` 允许 http（本地调试约定），公网仍强制 https；是否收紧待确认。
- 通知在用户拒绝权限时静默不弹，没有引导用户去系统设置的提示。
- 采购「明天需补买」的取整方式和展示位置（提示行而非并入列表）是按现有风格实现的，属待确认业务规则。

---

## 六、是否达到发布条件

**未达到。** 对照任务书第八节：自动化测试和 CI 已有基础，但营养数据可信度、AI 安全/隐私、应用内备份恢复、签名 Release、旧版升级及真机/界面验收仍未完成。当前 `main` 已合并 PR #3，且 v1.1.0 已发布为未签名 APK；不能以旧报告中的“仍在整改分支/尚未发版”描述当前状态。

---

## 七、留给阶段 D 的事项

1. 实现数据备份/恢复（含导出与导入校验）。
2. 补 Room Migration 测试至全部历史版本，并加入迁移前备份。
3. 拆分 `MainViewModel` 为 Repository/UseCase，不改变行为。
4. 用真实旧版本做覆盖安装升级测试，真机验证通知权限与后台定时。
5. 补界面级验收清单并持续记录至 `TEST_REPORT.md`，修复 `DefaultLocale` 警告并评估依赖升级。
6. 更新 README 与版本说明。

---

## 八、待用户确认

1. 首页今日任务面板内容与待买项数口径是否符合预期。
2. 暗色模式只跟随系统，还是需要手动开关。
3. 「明天需补买」的数量取整规则与展示位置。
4. 营养来源标记的可选枚举是否只保留现有项。
5. 是否放开在真机 50c8d454 上验证调试包。
6. 上述阶段 D 事项的排期与是否合并本 PR。
