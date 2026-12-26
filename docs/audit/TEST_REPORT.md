# 膳时记（XiangMealPlanner）测试报告

- 审查基准：`main`，`1de0cfa2a9bade6cecdc2ae6cbef974e520307b8`
- 报告日期：2026-12-26
- 主要自动化证据：GitHub Actions CI `51924926652`，运行于当前 main 提交

## 自动化结果

| 检查 | 结果 | 证据/说明 |
|---|---|---|
| JVM 单元测试 | **通过：256/256**，19 个测试套件，0 失败、0 错误、0 跳过 | CI artifact `test-results/testDebugUnitTest/TEST-*.xml` |
| Android 仪器测试 | **通过：28/28** | CI `connectedDebugAndroidTest`，API 34 模拟器，`Starting 28 tests` / `Finished 28 tests` |
| Android Lint | **通过但有警告**：0 error、29 warning | `GradleDependency` 16、`NewerVersionAvailable` 6、`DefaultLocale` 2、`AndroidGradlePluginVersion` 2、`OldTargetApi` 1、`ObsoleteSdkInt` 1、`UseKtx` 1 |
| Debug 构建 | **通过** | CI `assembleDebug` |
| Release 构建 | **构建通过，签名验收失败** | CI `assembleRelease` 通过；Release workflow 日志确认签名 secrets 未配置，发布产物为 `XiangMealPlanner-v1.1.0-unsigned.apk` |
| 单测覆盖率报告 | **已生成，未核验覆盖率阈值** | CI 执行 `createDebugUnitTestCoverageReport`；任务书未给出覆盖率门槛 |
| PR #1 测试体系 | **已合并，检查通过** | PR #1 已合并到 main，CI / test 成功 |

## 覆盖情况

| 任务书要求 | 当前证据 | 状态 |
|---|---|---|
| NutritionCalculator 单测 | `NutritionCalculatorTest`；256 条 JVM 单测均通过 | 已有 |
| MealPlanGenerator 单测 | `MealPlanGeneratorTest`，含锁定/约束等规则 | 已有 |
| ProcurementEngine 单测 | `ProcurementEngineTest`，当前仍无采购数量手动编辑行为可测 | 部分 |
| 食材单位转换 | `AiDataRulesTest` 覆盖重量单位转克；未发现网页菜谱导入单位转换的专门测试 | 部分 |
| Room DAO / 事务 | DAO 仪器测试、`TransactionRollbackTest` | 已有 |
| Room Migration | `MigrationTest` 覆盖 v6→v9 与旧行保留 | 部分：v6 之前版本和真实旧库未覆盖 |
| AI 库存操作 | 规则、应用逻辑、事务回滚均有测试 | 部分：`AiApiClient` 的模型响应解析没有专门测试 |
| AI 菜谱输出校验 | `AiRecipeValidatorTest`、草稿测试 | 部分：不覆盖 HTTP/JSON 响应解析 |
| API Key 加密 | 实现位于 `ApiKeyCrypto.kt`，未发现对应加密/解密单测 | 未覆盖 |
| 通知与定时任务 | `DailyReminderWorkerTest` 仪器测试通过 | 部分：没有真实设备后台唤醒验证 |
| ViewModel / Compose UI | 未发现对应 ViewModel 或 Compose UI 行为测试 | 未覆盖 |
| 备份恢复 / Release 升级 | 无应用内备份恢复测试；未做旧版本覆盖安装升级 | 未覆盖 |

## 本地与设备验证限制

- 本次尝试运行 `./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease` 未完成：环境只有 Temurin JDK `27.0.1.1`，而项目 CI 配置使用 JDK 17；首次 Gradle daemon 意外退出，降低内存重试仍因 JDK 版本环境失败。不能将该本地尝试记为通过。
- `adb devices -l` 未发现可用设备或模拟器；本次没有重新执行 UI、通知权限、后台唤醒或真机升级点验。既有审计中的模拟器记录是历史证据。
- CI 的 Release 构建成功仅证明 APK 可构建；v1.1.0 实际发布为未签名 APK，不能证明用户可安全覆盖升级。

## 结论

当前自动化 CI 通过，核心业务已有较多规则与数据库测试；但 AI 输入解析、密钥加密、UI/ViewModel、旧版本迁移、备份恢复和 Release 升级仍存在测试空白。结合营养种子数据核实状态、AI 默认值校验、签名和设备验收缺口，**测试体系和任务书验收均未全部完成，当前不能判定达到发布条件**。
