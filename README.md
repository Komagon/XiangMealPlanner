# 膳时记（XiangMealPlanner）

结合全国多地域饮食习惯（八大菜系 + 东北/西北/京津/云贵）、二十四节气与全人群均衡营养目标设计的原生 Android 应用（Kotlin + Jetpack Compose + Room + DataStore + WorkManager + AlarmManager）。离线优先、零服务器成本，支持按需接入自定义大模型 API 与第三方菜谱网页导入，打开 Android Studio 即可同步构建并安装到真机。

## 下载

- **预览版（Preview）**：[v1.0.0-preview](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.0.0-preview) — Debug 签名的 APK，用于内部测试，功能可能不稳定，请勿用于生产环境。
- 后续正式版发布后会在此处更新稳定版下载链接。

## 名称由来

- **膳（食也）**：关注一日三餐吃什么、需要哪些食材、具体怎么做。
- **时**：顺应四时节气安排饮食，记住买菜与备货时间，支持定时提醒不错过采购。
- **记**：记录家庭成员的饮食习惯与营养需求，沉淀家庭个性化菜谱与自创拿手菜。

## 应用功能模块

| 模块 | 规划定位 | 当前实现（对应页面） |
| --- | --- | --- |
| **1. 节气与应季食材** | 结合节日与二十四节气匹配应季食材 | 已实现**二十四节气**判断与应季菜谱推荐权重（**「食谱」**）；*节日食俗推荐规划中* |
| **2. 营养与饮食目标** | 参考营养成分、热量与摄入目标制定饮食方案 | 基于 Mifflin-St Jeor 公式与成员饮食标签计算热量目标、份量系数与控钠/控糖约束（**「我的」**） |
| **3. 每餐食谱推荐** | 根据食材与目标推荐每餐菜谱，实现控食与营养均衡 | 支持硬约束过滤、防重排菜、1菜简餐至3菜1汤搭配切换与锁定（**「食谱」**） |
| **4. 冰箱库存管理** | 记清现有与缺口食材，科学搭配并降低过期浪费 | 支持录入自定义食材、保鲜天数与过期不抵扣拦截、按库存调食谱、多选与一键清理（**「库存」**） |
| **5. 食谱与采购分享** | 分享每日菜单讨论规划，或发给家人按单代买 | 支持系统分享当餐菜单/食材与待购清单，买完勾选后事务化一键入库（**「食谱」/「采购」**） |
| **6. 自定义与导入菜谱** | 录入家庭偏好与自创拿手菜，持续丰富菜谱库 | 内置 154 道菜谱，支持手工新增/删除私房菜及第三方网页 JSON-LD/Meta 导入与站内搜索（**「名单」**） |
| **7. AI 智能助手** | 拿不定主意时提供推荐与思路辅助决策 | 支持 OpenAI 兼容 / OpenRouter / Ollama 接口，用于 AI 菜谱推荐、一句话管库存与采购建议；断网自动回退离线算法 |
| **8. 定时提醒与备货** | 防止因忙碌忘记采购，更好安排家庭活动 | `WorkManager` + `AlarmManager` 双重兜底提前一天提醒（默认 `19:00`），1 / 2 / 3 天备货天数持久化保存 |

## 新手快速上手指南（5 步用起来）

1. **先建家人档案与偏好（底部「我的」）**
   - 添加一起吃饭的成员，填好身高、体重、活动量、目标（减脂 / 维持 / 增肌）、辣度上限和饮食特征（如 `控糖减脂`、`老人少盐软烂`、`儿童补钙`、`孕妇高蛋白叶酸`、`增肌高蛋白`、`胃肠偏弱少辣`）；临时不回家吃饭时只需关闭开关。
   - 在**个性化饮食偏好**中设置忌口食材、口味爱好与偏好菜系；**忌口与辣度上限作为硬约束**，无符合条件的菜品时留空并提示，不会静默回退到含过敏原或过辣的菜。
   - （可选）在 **AI 大模型设置** 中填入 OpenAI 兼容接口或本机/HTTPS 版 Ollama 地址、模型名与 API Key，开启后可直接使用 AI 菜谱推荐、一句话管库存与采购分析；关闭或断网时自动使用本地离线排菜算法。
   - 确认**提前一天提醒时间**（默认 `19:00`），可点「立即发送测试提醒」检查通知是否正常弹出（测试提醒不会改动你当前选择的备货天数与采购清单）。
2. **盘点现有冰箱（底部「库存」）**
   - 首次启动为空库存（不预置假库存），点「添加」录入家里现有食材，或在 **「自定义新食材」** 自行填写名称、分类、单位、数量和保鲜天数。
   - 开启 AI 后可在 **「AI 一句话管库存」** 输入自然语言（如「买了半斤牛肉和两个番茄，青椒放坏了」），确认后在数据库事务内自动换算并入库/更新/删除。
   - 点 **「按库存调食谱」** 优先消耗现有食材；日常整理支持 **「单选/多选」** 批量删除与 **「一键清理」**（仅清过期项 / 清空全部）。
3. **确认并锁定食谱（底部「食谱」）**
   - 切换 **「今日食谱 / 明日规划」** 查看当餐安排，参考**二十四节气推荐**与**智能菜量与份量推荐**（支持「一键采用推荐菜量并重排」）。
   - 午/晚餐卡片支持直接切换 `1菜简餐 / 荤素搭配 / 2菜1汤 / 3菜1汤`；主食（大米/糙米）按加权主食系数每餐统一算一次。
   - 支持 **「AI 智能推荐菜谱」**、**「随机换」**（优先避开当天已选菜）、**「自选菜谱」**、**「锁定食谱」** 与 **「分享菜单与食材」**。锁定状态在引擎层统一拦截，任何换菜、选组合、加入菜谱或按库存调整入口均需先解锁。
4. **按差额去买菜（底部「采购」）**
   - 选择备货天数（未来 **1 / 2 / 3 天**，已持久化保存，重启或定时提醒不会重置为 1 天），自动汇总总需求并扣减**未过期**冰箱库存（过期库存不抵扣并在备注中提示），按保质期标注优先级，支持 **AI 采购与保鲜建议**。
   - 点 **「分享待购清单」** 发给家人代买；买完勾选已购项，点 **一键入库** 在事务内原子加回冰箱并重置保质期。
5. **管好自家菜谱库与网页导入（底部「名单」）**
   - 按 **早餐 / 中餐 / 晚餐** 浏览全部 154 道内置菜谱及自创/导入菜谱，支持搜索和菜系筛选，一键加入今日/明日食谱。
   - 展开 **「第三方菜谱网站导入与搜索」** 粘贴任意菜谱详情页链接即可解析导入并预览（支持 Schema.org `Recipe` JSON-LD 与网页 Meta 信息提取），也可输入关键词调用系统原生搜索进行站内定向检索。
   - 点 **「新增食谱」** 可手工录入私房菜与未收录新食材；自创/导入菜谱（ID ≥ 1000）可随时删除。

## 核心功能

1. **家庭多人营养档案与个性化菜量/份量计算**
   - 按每人性别、年龄、身高、体重、活动水平、目标与特殊需求计算个体热量目标（Mifflin-St Jeor 公式），取全员最严格的辣度上限与控钠约束。
   - 个体化份量系数：`个人目标热量 ÷ 1900 kcal`（`0.55–1.45` 份，按 `0.05` 取整）；含「控糖减脂」成员时主食系数额外 `× 0.80`，并同步作用于营养展示与采购清单主食计算。
   - 个性化设置支持忌口过滤、口味与菜系偏好、**设置初始化**（恢复默认饮食与提醒设置，**保留**自创菜谱、冰箱库存与 AI 接口配置）、快速上手指南、版本更新与版权声明。
2. **均衡食谱规划、节气推荐与统一主食核算（食谱页）**
   - 内置 **71 种常见食材** 与 **154 道菜谱**（八大菜系各 14 道），覆盖 **15 类地域与人群风格**（八大菜系 + 东北/西北/京津/云贵 + 素食/轻食/营养家常），均配 3 步简易做法。
   - **硬约束与防重**：忌口食材与辣度上限过滤为空时直接留空不回退；单品换菜优先排除当天其他槽位已选菜品；只要当日已有菜目即视为已生成，避免某餐无候选时切 Tab 误覆写。
   - 支持二十四节气匹配推荐、菜品与食材分栏对照、随机换/自选菜谱与系统分享。
3. **AI 大模型增强（零新增依赖）**
   - 基于原生 `HttpURLConnection` + `org.json` 在 `Dispatchers.IO` 调用，兼容 **OpenAI `/chat/completions` 接口**（如 OpenRouter、DeepSeek、通义千问等）及**本机/HTTPS 版 Ollama**。
   - **测试连接顺序保存**：单协程先写入 DataStore 再发起测试，避免并发读取旧配置；自动补全 `/v1/chat/completions` 并校验协议前缀。
   - **思考模型与 OpenRouter 适配**：兼容 `reasoning` / `reasoning_content`、数组型 `message.content`、HTTP 200 内嵌上游报错与 `finish_reason` 截断诊断；对 OpenRouter 请求自动下发 `"reasoning": { "effort": "low", "exclude": true }`（测试连接保留思考回退）。
   - **当前 `maxTokens` 上限**：测试连接 `2560`、菜谱推荐 `24000`、库存解析 `12000`、采购分析 `12000`（读取超时 `60s`）。
4. **第三方菜谱网站导入与站内搜索（名单页）**
   - `RecipeWebImporter` 自动解析标准 **Schema.org `Recipe` JSON-LD**（含 `@graph`、食材、步骤、耗时与菜系）及中文/公制单位换算；「适量 / 少许 / 若干」默认按 `5g` 估算且采用整词匹配（避免误删「半肥瘦」等食材名中的字符）；无 JSON-LD 时回退解析 `og:title` / `og:description`。
   - 站内搜索通过 `site:<域名> <关键词> 菜谱` 调用系统原生 `Intent.ACTION_WEB_SEARCH`（无关键词时直接打开目标站点），不硬编码第三方搜索引擎 URL。
5. **备货差额、采购清单与库存管理（采购页 / 库存页）**
   - 汇总未来 1 / 2 / 3 天用料与按主食系数折算的大米/糙米，仅扣减未过期库存并按保质期取整（≤ 7 天按 `50g`、> 7 天按 `100g` 向上取整）；已购一键入库与清单重建全程在 Room 事务内执行。
   - 库存页支持单选/多选批量删除、一键清理（仅过期 / 清空全部）、按库存调食谱及未匹配食材联网搜索录入。
6. **高可靠提前一天定时提醒**
   - 采用 **WorkManager（`DailyReminderWorker`）主兜底 + `AlarmManager` 辅助触发** 的双保险调度，重型排菜/清单/通知逻辑全部放在 Worker 内执行，避免 BroadcastReceiver 10s 超时。
   - 支持监听 `ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` 权限变更后自动重排、开机恢复、Android 12+ 精确闹钟降级，并使用自有矢量通知小图标与通用菜系文案。

## 后续规划

- **传统节日与时令饮食匹配**：在现有二十四节气推荐基础上，进一步结合传统节日（如冬至、腊八、端午等）推荐应景菜品与食材。
- **更多家庭饮食记录与扩展**：持续完善家庭成员偏好沉淀、自创菜谱管理与营养分析能力。

## 界面设计规范

- 采用 **Swiss 平面网格** 设计语言：`#FFFFFF` / `#F5F5F7` 背景、`#111111` 主文字、`#E4E4E7` 细线描边、`4.dp` 圆角与 `0.dp` 阴影，搭配深色模式自适应配色。
- 双语义强调色与错误令牌（均满足 **WCAG AA ≥ 4.5:1** 对比度）：主色/错误色 **朱砂红 `#C93A22`**（白底/白字对比度 `5.11:1`，浅红容器 `#FFEFEA` `4.57:1`；深色 `#FF6B52` `6.72:1`；用于主操作、表单错误、警示与控钠提醒），辅助色 **深森绿 `#116A4B`**（白底 `6.59:1`；深色 `#4DC496` `8.67:1`；用于节气推荐、营养进度、采购完成度、新鲜库存、AI 与网页导入操作）；深色模式显式区分 `outline`（`#27272A`）与 `outlineVariant`（`#3F3F46`），确保停用/分节边框在深浅色下均清晰可见。
- 排版与无障碍细节：KPI、营养数值、库存克重、采购数量与成员热量统一启用等宽数字（`fontFeatureSettings = "tnum"`）；按钮文案与导航标签限制单行防截断；图标按钮统一使用 `Spacer(6.dp)` 间距；临期/过期提醒搭配 `WarningAmber` 图标，AI 待确认库存命令搭配增/改/删图标，停用成员显示「已暂停」文字标识，避免仅靠颜色区分状态。
- 表单校验与反馈：AI 设置面板实时校验 Base URL（协议与非回环明文 HTTP）、模型名与必填 API Key，并在 `apiKeyEncryptFailed` 时展示高对比度错误提示条；「我的」页备菜提醒时间（`0–23` 时 / `0–59` 分）与成员档案（姓名、年龄 `1–105`、身高 `60–220 cm`、体重 `10–180 kg`）均提供字段级 `isError` + `supportingText` 校验并匹配数字键盘；AI 加载态按钮显示明确状态文案（`测试中…` / `生成中…` / `解析中…`）。
- 交互与空状态：底部「采购」页签带实时待购数量角标与完整无障碍语义；采购清单支持整行勾选热区与触感反馈；采购、库存与名单页空状态均提供图标与明确操作按钮；各页列表统一预留 `24.dp` 底部留白；Tab 切换使用 `Crossfade`，卡片展开与进度条均配备平滑原生动画。

## 安全与数据保护

- **API Key 本地加密**：使用 Android Keystore（AES-256-GCM，`ApiKeyCrypto`）加密存储在 DataStore 中；加密失败时**拒绝明文落盘**并在 `UserProfile` 中记录 `apiKeyEncryptFailed` 状态，兼容旧版明文 Key 自动升级。
- **网络安全配置**：通过 `res/xml/network_security_config.xml` 默认禁止明文 HTTP，仅放行本机与模拟器回环地址（`localhost`、`127.0.0.1`、`10.0.2.2`、`10.0.3.2`）；`AiApiClient` 发送 API Key 前强制校验非私网地址必须使用 HTTPS，并本地拦截空 Key 请求。
- **云备份与迁移隔离**：`backup_rules.xml` 与 `data_extraction_rules.xml` 保留 Room 数据库备份，明确排除 `datastore/` 与 `sharedpref`，避免密钥进入云备份或设备迁移。
- **网页导入 SSRF 防护**：`RecipeWebImporter` 关闭自动重定向，逐跳校验（最多 5 跳）协议仅限 `http`/`https`，拦截回环、链路本地、私网与组播 IP，并在读取正文前校验 `Content-Type`（仅允许 `text/html`、`application/xhtml`、`text/plain`）。
- **数据库 Schema 导出与迁移框架**：已开启 `exportSchema = true` 并配置 `room.schemaLocation`（`app/schemas`），在 `AppDatabase.ALL_MIGRATIONS` 中预留显式迁移注册表；已移除 `fallbackToDestructiveMigration()`，防止升级时静默清空用户数据。
- **非级联安全写入与事务一致性**：`MealPlanDao` 使用 `insertPlanIgnore` + `ensurePlanExists` + `deleteItemsByDate` 替代 `OnConflictStrategy.REPLACE`，消除外键 `ON DELETE CASCADE` 误删与静默解锁；播种、排菜、采购清单重建、已购入库及 `applyAiPantryCommands` 全部在 `withTransaction` 内执行。

## 目录结构

```text
.github/
└── workflows/
    └── release.yml                       # GitHub Actions 自动构建并发布 Release APK
app/
├── schemas/                              # Room exportSchema 导出的表结构 JSON 目录
└── src/main/
    ├── AndroidManifest.xml               # 图标、权限、networkSecurityConfig 与广播声明
    ├── assets/
    │   └── seed_data.json                # 71 种食材与 154 道多地域全人群食谱种子数据
    ├── java/com/xiangmeal/planner/
    │   ├── XiangMealApp.kt               # 应用启动、种子加载与提醒恢复（按持久化备货天数）
    │   ├── MainActivity.kt               # 通知权限申请与通知跳转
    │   ├── di/AppContainer.kt            # 轻量手动依赖注入（含事务执行器与 AiApiClient）
    │   ├── ai/
    │   │   ├── AiConfig.kt               # AI 接口预设与数据结构（含 HTTP 明文限制说明）
    │   │   └── AiApiClient.kt            # OpenAI 兼容 / OpenRouter / Ollama 零依赖客户端
    │   ├── data/
    │   │   ├── local/
    │   │   │   ├── entity/Entities.kt    # Room 实体（食材/菜谱/食谱计划/库存/采购/家庭成员）
    │   │   │   ├── dao/Daos.kt           # DAO（非级联安全写入与关联查询模型）
    │   │   │   ├── AppDatabase.kt        # Room 数据库（version = 6，exportSchema + Migration）
    │   │   │   └── SeedDataLoader.kt     # 事务化初始种子与默认成员加载（无假库存）
    │   │   ├── preferences/
    │   │   │   ├── ApiKeyCrypto.kt       # Android Keystore AES-256-GCM 加密（禁明文回退）
    │   │   │   └── UserPreferences.kt    # DataStore 偏好、备货天数持久化与保留式初始化
    │   │   └── remote/
    │   │       └── RecipeWebImporter.kt  # 第三方菜谱网页导入（JSON-LD/Meta）与 SSRF 校验
    │   ├── domain/
    │   │   ├── NutritionCalculator.kt    # 家庭多人营养目标、个体系数与智能菜量推荐
    │   │   ├── SolarTermHelper.kt        # 二十四节气判断与菜谱匹配权重
    │   │   ├── MealPlanGenerator.kt      # 硬约束排菜、锁定拦截、搭配切换与按库存调菜
    │   │   ├── ProcurementEngine.kt      # 事务化清单重建/入库、过期过滤与主食系数核算
    │   │   └── OnlineRecipeSearchHelper.kt # 系统原生联网菜谱搜索助手
    │   ├── reminder/
    │   │   ├── DailyReminderWorker.kt    # WorkManager 每日排菜/算清单/发通知兜底 Worker
    │   │   ├── ReminderScheduler.kt      # WorkManager + AlarmManager 双重提醒调度
    │   │   ├── DailyPlanReminderReceiver.kt # 闹钟与精确闹钟权限变更接收器
    │   │   ├── BootCompletedReceiver.kt  # 开机恢复提醒
    │   │   └── NotificationHelper.kt     # 通知渠道与通用提醒卡片
    │   └── ui/
    │       ├── theme/
    │       │   ├── Theme.kt              # Swiss 双色主题（朱砂红 + 深森绿，支持深浅色）
    │       │   └── SwissComponents.kt    # SwissPanel / SwissMetricStrip / SwissSectionHeader
    │       ├── ShareHelper.kt            # 食谱与采购清单系统分享文案生成
    │       ├── viewmodel/MainViewModel.kt # 全局状态管理、事务化 AI 操作与网页导入调度
    │       ├── MainScreen.kt             # 底部 5 页签导航（食谱/名单/采购/库存/我的）
    │       └── screens/
    │           ├── AiUiSections.kt       # AI 设置卡片、食谱推荐卡片与一句话管库存卡片
    │           ├── MealPlanScreen.kt     # 今日/明日食谱、节气与智能菜量推荐、对照与选菜
    │           ├── RecipeCatalogScreen.kt # 食谱名单、第三方网站导入/搜索、新增与删除自创菜谱
    │           ├── ShoppingScreen.kt     # 采购差额清单、AI 采购建议、一键入库与分享
    │           ├── PantryScreen.kt       # 库存增删改、多选清理、按库存调菜与联网搜菜谱
    │           └── ProfileSettingsScreen.kt # 家庭成员、饮食偏好、AI 配置、提醒与系统信息
    └── res/
        ├── drawable/
        │   ├── ic_stat_meal_plan.xml     # 自有通知栏矢量小图标
        │   └── ...                       # 「膳时记」自适应图标前/背景矢量图
        ├── mipmap-anydpi-v26/            # 自适应桌面图标声明（含圆形与 monochrome 层）
        ├── values/strings.xml            # 应用名「膳时记」与通知文案
        └── xml/
            ├── network_security_config.xml # 网络安全策略（默认禁 HTTP，仅放行本机回环）
            ├── backup_rules.xml          # 旧版云备份规则（排除 datastore/sharedpref）
            └── data_extraction_rules.xml # Android 12+ 云备份与设备迁移隔离规则
```

## 营养与分量计算说明

- 日常计算参考国际常用的 **Mifflin-St Jeor** 基础代谢公式，以及**《中国居民膳食指南（2022）》**与 **WHO** 关于控钠、膳食纤维与粗细搭配的通用建议（仅供日常家庭排菜参考，不替代临床营养或医疗建议）。
- 菜品单份克重来自 `seed_data.json` 经验值；最终用量 = `单份克重 × 全家加权份量系数`；主食基准为午餐每人 `大米 67g + 糙米 28g`、晚餐每人 `大米 52g + 糙米 23g`，含控糖成员时主食部分同步按 `stapleRiceFactor / servingMultiplier` 折算。

## 技术栈与环境

- **语言与界面**：Kotlin 2.0.21 + Jetpack Compose（Material 3，Compose BOM 2024.11.00）
- **本地存储**：Room 2.6.1（KSP 2.0.21-1.0.28，`version = 6`，`exportSchema = true`）+ DataStore Preferences 1.1.1
- **后台调度**：WorkManager 2.9.1 + AlarmManager（精确闹钟权限变更监听与自动降级）
- **构建环境**：Gradle 8.14.5 / Android Gradle Plugin 8.13.2 / JDK 17+
- **兼容范围**：最低 Android 8.0（API 26），targetSdk 35

## 如何在本地构建并运行

1. **安装 Android Studio**：前往 [Android Studio 官网](https://developer.android.com/studio) 安装最新版（macOS Apple Silicon 请选择 `mac_arm` 版本）。
2. **打开本项目**：启动 Android Studio，选择 **Open** 并打开 `/Volumes/DISCa/食材采购规划大师`。
3. **等待 Gradle Sync**：首次同步会自动拉取 Gradle 与项目依赖（需联网），首次编译时 KSP 会自动将 Room v6 表结构导出到 `app/schemas/`。
4. **运行到手机或模拟器**：连接已开启 USB 调试的 Android 设备（或启动模拟器），点击顶部 **Run** 即可编译安装。

## 运行测试

- **JVM 单元测试**：在项目根目录执行 `./gradlew testDebugUnitTest`，覆盖营养计算、采购清单、排菜引擎、种子数据校验与固定种子属性测试。用例数以 `app/build/test-results/testDebugUnitTest/` 下 XML 的 `tests/failures` 为准；加 `--rerun` 可避免 Gradle 直接复用上次结果。
- **单元测试覆盖率**：执行 `./gradlew createDebugUnitTestCoverageReport`，HTML 报告在 `app/build/reports/coverage/test/debug/`（AGP 内置，无需额外插件）。
- **设备/模拟器测试**：连接设备或启动模拟器后执行 `./gradlew connectedDebugAndroidTest`，覆盖事务回滚、Room schema 校验与每日提醒 Worker。
- **持续集成**：`.github/workflows/ci.yml` 会在 push 到 `main` 和所有 Pull Request 上运行单元测试、lint 与覆盖率报告；Release 流程打包前也会先跑一遍单元测试。

## 注意事项

- **国产安卓机后台提醒**：应用已采用 WorkManager + AlarmManager 双重保障，但仍建议在系统设置中为「膳时记」开启**自启动**，并将省电策略设为**无限制**，确保提前一天定时提醒准时送达。
- **局域网 HTTP 版 Ollama**：受 Android 网络安全策略限制，默认仅对 `localhost` / `127.0.0.1` / `10.0.2.2` / `10.0.3.2` 放行 HTTP；真机连接局域网 Ollama 建议通过反向代理配置 HTTPS 后填入 `https://` 地址。
- **数据库版本升级**：已开启 `exportSchema = true` 并移除破坏性迁移；后续修改 Room 实体并升级 `version`（如 `6 → 7`）时，请在 `AppDatabase.ALL_MIGRATIONS` 中编写并注册显式 `Migration`。
- **联网与 AI 隐私**：所有家庭成员、库存与自创菜谱均保存在设备本地；AI API Key 仅在你主动点击调用时加密存储后直连你填写的接口地址，应用不设自建后端服务器。

## 下载

- **预览版（Preview）**：[v1.0.0-preview](https://github.com/Komagon/XiangMealPlanner/releases/tag/v1.0.0-preview) — Debug 签名的 APK，用于内部测试，功能可能不稳定，请勿用于生产环境。
- 后续正式版发布后会在此处更新稳定版下载链接。
