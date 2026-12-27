# P0 设计：备份恢复 + CI 补强

状态：设计稿，待 Shine 审阅后写代码。关联 issue #8。制定 2026-12-26，依据 main@9658425 实查。

总原则：AI 不参与备份恢复的任何环节。导出、校验、写入全是本地确定性逻辑。

## 一、现状（证据）

- Room 数据库 v9，8 张表：ingredients / recipes / recipe_ingredients / meal_plans / meal_plan_items / pantry_lots / shopping_items / family_members（`data/local/AppDatabase.kt:24-36`），迁移链 6→7→8→9 齐全，exportSchema=true
- 种子数据与用户数据靠 id 段区分：自建 id 从 1000 起，种子导入用 insertMissing 不覆盖（`data/local/SeedDataLoader.kt:18,131`，SEED_DATA_VERSION=2）
- 设置在 DataStore `user_profile_prefs`（`data/preferences/UserPreferences.kt:16`），含 AI 配置；API Key 经 ApiKeyCrypto 加密存储（同文件 :59,117 附近）
- 系统云备份仅含 database 域（`res/xml/backup_rules.xml`、`data_extraction_rules.xml`），DataStore 不在内；无应用内导出/导入
- 现有分享只有文本分享（`ui/ShareHelper.kt:16` shareText），无文件导出
- DAO 已有 getAll 类查询（`data/local/dao/Daos.kt`：IngredientDao.getAll :105 等），导出侧基本不用新增查询；导入侧需要批量写入与清空方法

## 二、备份文件格式（JSON）

文件名：`xiangmeal-backup-YYYYMMDD-HHmm.json`，经系统文件选择器（SAF CreateDocument/OpenDocument）读写，不申请存储权限。

```json
{
  "format": "xiangmeal-backup",
  "formatVersion": 1,
  "exportedAtEpochMillis": 0,
  "appVersionName": "1.1.2-beta",
  "appVersionCode": 4,
  "dbSchemaVersion": 9,
  "seedDataVersion": 2,
  "familyMembers": [ ... ],
  "customIngredients": [ ... ],
  "customRecipes": [ ... ],
  "recipeIngredients": [ ... ],
  "pantryLots": [ ... ],
  "mealPlans": [ ... ],
  "mealPlanItems": [ ... ],
  "shoppingItems": [ ... ],
  "preferences": { ... }
}
```

导出范围决策：
- 家庭成员：全量（family_members 全表）
- 食材：只导出自建食材（id >= 1000）+ 被用户改过营养的种子食材（nutritionUpdatedAt 非空或 nutritionSourceTag 非空）。种子原样数据不导出，靠 seed_data.json 重建，避免备份文件随种子膨胀、也避免旧种子覆盖新种子
- 菜谱：只导出自建菜谱（id >= 1000，含私房菜与网页/AI 采纳菜谱）及其 recipe_ingredients 交叉引用。种子菜谱不导出
- 库存批次、菜单、采购清单：全量（均为用户数据）
- 设置：导出 UserProfile 全部字段，**唯独不导出 aiApiKey**（密钥不进备份文件，与凭证隔离原则一致；换机后用户重新填）。aiEnabled/aiProvider/aiBaseUrl/aiModel 可导出

## 三、导入流程（版本校验 + 事务 + 回滚）

1. 解析：JSON 解析失败或 format 不符 → 直接拒绝，不动现有数据
2. 版本校验：
   - formatVersion > 本机支持上限 → 拒绝，提示升级 App
   - dbSchemaVersion > 本机数据库版本（9）→ 拒绝（新版备份不能导入旧版 App）
   - dbSchemaVersion < 本机版本 → 按字段兼容导入：缺失字段用实体默认值（与迁移默认值一致，如 pregnancyStage 默认空串）；未知字段忽略
3. 引用完整性预检（写库前全量校验，任一失败整体拒绝）：
   - pantry_lots / shopping_items / recipe_ingredients 引用的 ingredientId 必须存在于「种子食材 ∪ 备份自建食材」
   - meal_plan_items 引用的 recipeId 必须存在于「种子菜谱 ∪ 备份自建菜谱」
   - 数值域校验：grams >= 0 且有限；营养值 null 或 >=0 且有限（沿用 Entities.kt nutritionState 的校验口径）；spiceLevel 0..3
4. 用户确认：展示备份摘要（导出时间、成员数、库存批次数、私房菜数）+ 明确警告「将覆盖当前全部家庭数据」，确认后才写
5. 事务写入：Room `withTransaction` 内依次清空用户表（family_members、pantry_lots、shopping_items、meal_plan_items、meal_plans、自建 recipes/recipe_ingredients、自建 ingredients）→ 按外键顺序写入。任一步异常自动回滚，原数据完整保留
6. 设置写入：DataStore edit 一次性写入（不含 aiApiKey，保留本机现有 Key 不动）
7. 导入后：触发种子补齐检查（insertMissing 逻辑）确保种子完整；提醒调度按新设置重排

冲突策略：整包覆盖，不做逐条合并。理由：家庭单设备场景，合并语义（同名成员、同食材两批库存）无法确定性裁决；覆盖 + 事前摘要确认更可预期。导入前自动提示用户先导出当前数据留底（可选一键）。

## 四、实现落点（待审后编码）

- `data/backup/BackupExporter.kt` / `BackupImporter.kt` / `BackupFormat.kt`（DTO + 校验纯函数，可 JVM 单测）
- DAO 补：各表 getAll（缺的补）、deleteAllUserData 类方法；写入复用现有 insertAll/insertMissing
- UI：ProfileSettingsScreen 加「备份与恢复」区，SAF 文件选择器；导入摘要确认对话框
- 测试：格式往返（导出→导入→数据等价）、版本拒绝、引用完整性拒绝、事务回滚（注入坏数据后原数据不变）、apiKey 不进备份文件断言

## 五、CI 补强设计

现状：`.github/workflows/ci.yml` 两 job（test：单测+Lint+debug/release 构建+覆盖率；android-test：模拟器仪器测试），注释明示「CI 中不签名、不发布」。签名脚手架已在 `app/build.gradle.kts`（环境变量 RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD 或 keystore.properties；hasReleaseSigning 为假时 release 未签名）。

补强方案（只改 ci.yml，不动构建脚本）：
1. 新增 `release` job，仅 tag 推送（`v*`）或手动 workflow_dispatch 时运行，普通 push/PR 不触发
2. Secrets 存在才签名：job 内先检查 `secrets.RELEASE_KEYSTORE_BASE64` 是否为空；为空则跳过签名步骤并在日志明示「未配置签名 Secrets，产出未签名包」，不让 CI 变红
3. 签名流程：base64 解码 keystore 到 runner 临时目录 → 以环境变量注入上述四个 RELEASE_*（与 build.gradle.kts 现有读取方式对齐，零代码改动）→ assembleRelease → 上传 APK artifact；keystore 文件不进仓库、不进 artifact
4. 覆盖升级检查（android-test job 内加一步或独立 job）：模拟器先装上一版本 APK（artifact 或仓库内留存的旧版包）、写入标记数据、再 `adb install -r` 新版、断言数据仍在且 App 可启动。旧版包来源待定（见决策项）
5. 当前版本先在 CI 跑通一次（push 本分支或开 PR 触发），确认全绿再谈签名 job

分工重申：keystore 生成、密码保管、Secrets 填入由 Shine 本人完成，私钥不经任何 agent；agent 只写 workflow 与检查逻辑。

## 六、待 Shine 决策

1. 备份是否包含菜单历史（meal_plans 全量）还是只留未来菜单？（设计默认全量，文件不大）
2. 导入覆盖前是否强制自动留底导出？（设计默认可选一键）
3. 覆盖升级检查的旧版 APK 来源：仓库留存一个旧版包，还是 CI 从上一个 tag 现构建？
4. 签名 job 触发方式：tag 推送 / 手动触发 / 两者都要？
5. 首启引导与备份恢复的开发顺序（设计建议备份恢复先，引导后）
