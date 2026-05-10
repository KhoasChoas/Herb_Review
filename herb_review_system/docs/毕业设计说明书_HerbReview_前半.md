# 毕业设计说明书（前半部分 · 与《毕业设计说明书模板》版式对应）

> 使用说明：将下列各节按学校模板中的字体、字号、页眉页脚与目录样式排版到 `毕业设计说明书模板.docx` 中**「湘潭大学毕业设计 / 过 程 文 档」标题之前**的相应位置；封面与签字页请按学院要求替换占位符。
>
> **识图方案（本文档口径）：** 正文按 **饮片图像在服务端由本地 PyTorch 分类模型识别** 撰写；模型训练与权重产出路径为仓库 **`herb_review_system/local_herb_classifier/`**（如 `train_herb_classifier.py`、`runs/.../best_model.pt`），与 FastAPI 中 `HERB_LOCAL_MODEL_PATH` 配置及 `local_herb_model` 推理模块相对应。不在此说明书中展开可选云识图回退的实现细节。

---

## 封面（与模板字段对齐）

**湘潭大学**

**毕业设计说明书**

**题　　目：**　基于 Android 与 FastAPI 的中草药智能复核系统设计与实现

**学　　院：**　（请填写）

**班　　级：**　（请填写）

**学　　号：**　（请填写）

**姓　　名：**　（请填写）

**指导教师：**　（请填写）

**完成日期：**　2026 年 5 月

---

## 目　录（示例结构，页码请排版后自动生成）

摘要 …………………………………………………………… I  
Abstract ………………………………………………………… II  

第 1 章 绪论 …………………………………………………… 1  
　1.1 选题背景与意义 ………………………………………… 1  
　　1.1.1 行业背景与业务痛点 ………………………………… 1  
　　1.1.2 研究目的与工程意义 ………………………………… 2  
　1.2 国内外研究现状 ………………………………………… 3  
　　1.2.1 药房信息化与闭环管理 ……………………………… 3  
　　1.2.2 饮片图像识别与深度学习应用 ……………………… 4  
　　1.2.3 移动医疗与前后端分离架构 ………………………… 5  
　1.3 研究内容与论文结构 …………………………………… 6  

第 2 章 系统需求分析与相关技术 ……………………………… 7  
　2.1 业务角色与功能需求 ……………………………………… 7  
　　2.1.1 角色与权限模型 ……………………………………… 7  
　　2.1.2 用例与业务流程概述 …………………………………… 8  
　　2.1.3 功能需求规格说明 …………………………………… 9  
　2.2 非功能需求 ……………………………………………… 11  
　2.3 相关技术简介 …………………………………………… 12  

第 3 章 系统总体设计 …………………………………………… 14  
　3.1 设计原则与架构选型 ……………………………………… 14  
　3.2 逻辑分层与部署视图 ……………………………………… 16  
　3.3 功能模块划分 ……………………………………………… 18  

第 4 章 系统详细设计 …………………………………………… 20  
　4.1 数据模型与数据库设计 …………………………………… 20  
　4.2 服务端 API 设计 …………………………………………… 24  
　4.3 识别与图像存储设计 ……………………………………… 27  
　4.4 Android 客户端界面与流程设计 ………………………… 31  

第 5 章 总结与展望 ……………………………………………… 35  
　5.1 工作总结 …………………………………………………… 35  
　5.2 不足与展望 …………………………………………………… 36  

参考文献 ………………………………………………………… 38  
致　谢 …………………………………………………………… 39  
附录 A 缩略语 …………………………………………………… 40  
附录 B 核心数据项说明（节选） ……………………………… 41（可选）

---

## 摘　要

中药调剂与发药是保障患者用药安全的关键环节之一。处方经医师开具、药师调剂后，窗口或病区发药时必须在极短时间内完成「处方应付饮片」与「实际称取/分包饮片」的一致性核对。传统做法以 **人工目视比对** 为主：药师凭经验观察药材色泽、片型、气味与标签，口头或纸面确认。该模式在 **工作负荷高、光线与柜台环境多变、饮片形态受炮制与批次影响** 的条件下，容易出现 **视觉疲劳、注意力下降、形似药混淆** 等问题；一旦发生差错，事后往往难以 **还原每一步操作与证据**，不利于药事质控与纠纷举证。与此同时，国家与行业对合理用药、处方追溯、信息化留痕的要求不断提高，药房亟需一种 **不改变药师最终裁量权、但能将复核过程结构化、数据化** 的辅助手段。

在此背景下，本文以仓库工程 **HerbReview（中草药智能复核）** 为对象，完成从 **需求分析、总体架构、数据库与接口详细设计到 Android 客户端信息架构** 的系统化说明，并与现有实现相互对照。系统采用 **前后端分离** 形态：**Android 移动终端** 负责工号登录、处方检索、按处方行序引导拍摄或选择饮片图像、展示识别结果与人工判定入口；**Python FastAPI 服务** 以 **`/api/v1`** 为版本化前缀提供 REST 接口，完成 JWT 鉴权、会话与步骤的事务写入、**本地 PyTorch 分类模型推理** 及步骤图像落盘；**关系型数据库**（原型阶段为 SQLite，可迁移 PostgreSQL）持久化药师、处方抬头与明细、药材目录、复核会话、逐步识别结果、识别错误工单及多人复核结论等全链路数据。

**识图子系统** 是本文的技术重点之一。训练与导出流程位于 **`herb_review_system/local_herb_classifier/`**：使用 **`train_herb_classifier.py`** 在院内或脱敏样本集上训练 **ResNet50、EfficientNet‑B2** 等骨干网络，将饮片图像映射到 **离散类别空间**；推理时由服务端 **`local_herb_model`** 模块加载 **`HERB_LOCAL_MODEL_PATH`** 指向的 **`best_model.pt`** 检查点，对输入图像执行与训练一致的 **`torchvision` 预处理与 softmax Top‑K 推理**。由于训练类别名与 HIS/Excel 导入的 **标准应付药名** 可能存在拼写或别名差异，系统引入 **`BAIDU_HERB_ALIAS_JSON`（实为通用别名 JSON）** 做 **字符串级映射**；再结合 **期望药名优先（expected boost）** 与 **置信度阈值（needs_review）** 等规则，将模型输出折叠为 **`match_status`** 四态（`pending` / `correct` / `incorrect` / `needs_review`），并写入 **`session_steps`** 的 `llm_recognized_name`、`llm_confidence`、`llm_raw_response` 等字段，形成可审计的逐步记录。

在 **协同与质量管理** 维度，系统支持普通药师在权限允许时 **提交识别错误工单**（`error_reports`），其他药师在 **报错台** 查看关联步骤截图与模型原始输出，并给出 **确认错误、驳回或调整采纳药名** 等结论（`error_report_reviews`），从而将「模型不确定或与人判断不一致」的情况转化为 **可追踪的闭环流程**。对 **药剂科主任**，系统通过 **`director_work_overview`** 与 **`director_error_resolution_timeline`** 等 **SQL 视图** 暴露只读分析数据，支撑会话量、正确率、报错密度及处理时序的宏观把握。主数据层通过 **`import_from_excel.py`** 将医院既有 Excel（药师、饮片目录、处方）导入逻辑库，降低与线下台账的割裂感。

客户端采用 **Kotlin + Jetpack Compose + Material 3**，以底部导航组织 **工作台、复核、报错台、我的** 四大区域；科主任在 **我的** 中进入 **工作分析**。工程上可通过 **`local.properties`** 配置 **`herbApi.baseUrl`** 与后端联调，并在复核页使用 **自检卡片** 调用 **`/diagnostics/integration`** 等接口验证数据库与只读视图可用性。综上，本文为 **院内私有化部署、数据不出域、模型可迭代** 的智能饮片复核应用提供了可落地的设计蓝图，并为统一身份认证、对象存储、消息推送等生产化能力预留扩展边界。

**关键词：**　中草药复核；Android；FastAPI；PyTorch；饮片图像分类；处方追溯；协同工单；SQLite

---

## Abstract

Dispensing verification in hospital herbal pharmacies requires that each prescribed decoction piece line item be consistent with the physical herb presented to the patient. Traditional verification relies heavily on human visual inspection under time pressure and variable environmental conditions, which increases the risk of look-alike confusions and makes post-hoc traceability difficult. Regulatory and clinical governance trends further encourage structured workflows and auditable evidence for medication-related processes.

This thesis documents the **HerbReview** intelligent herb review system developed in a monorepo setting. The solution follows a **client–server separation**: **Android** clients capture step-wise images aligned with prescription line order, render recognition outcomes, and support human decisions; a **FastAPI** backend exposes **versioned REST APIs** under **`/api/v1`**, performs **JWT authentication**, manages transactional updates for review sessions and steps, and runs **server-side PyTorch inference** for herb image classification; a **relational database** stores master data (pharmacists, herb catalog, prescriptions and line items) and transactional data (sessions, per-step recognition artifacts, error tickets, peer reviews, and director analytics views).

The recognition pipeline is anchored in **`local_herb_classifier`**: training scripts such as **`train_herb_classifier.py`** produce a checkpoint (**`best_model.pt`**) containing **`classes`**, **`state_dict`**, and **`backbone` metadata**, while **`local_herb_model`** loads the checkpoint path from **`HERB_LOCAL_MODEL_PATH`**, applies **ImageNet-style normalization and resizing/cropping** consistent with validation transforms, computes **softmax probabilities**, and returns **Top‑K candidates**. A JSON alias map (**`BAIDU_HERB_ALIAS_JSON`**) maps raw class labels to canonical herb names used in prescriptions. Business rules combine **fuzzy name equivalence**, an **expected-name boost** when the prescribed herb appears among candidates with competitive scores, and a **confidence threshold** to mark borderline cases as **needs_review**. Results are persisted into **`session_steps`** together with optional image URIs after **base64 decoding and filesystem storage** under a date-partitioned directory served via **static mounting**.

For collaboration, the system models **error reports** and **error report reviews** so disagreements can be escalated, discussed, and resolved with explicit decisions. For department directors, **read-only analytics endpoints** consume SQL views that aggregate per-session correctness metrics and stitch error timelines across reporters and reviewers. The Android UI uses **Jetpack Compose** and **Material 3** navigation patterns, including a **self-check** surface that calls diagnostic endpoints during integration testing.

Overall, the design emphasizes **privacy-preserving on-prem inference**, **stable domain tables aligned with Excel import paths**, and **clear module boundaries** to ease future migration to PostgreSQL, object storage, enterprise identity providers, and richer notification channels.

**Key words:** herb dispensing review; Android; FastAPI; PyTorch; decoction-piece image classification; prescription traceability; collaborative workflow; SQLite

---

## 第 1 章 绪论

### 1.1 选题背景与意义

#### 1.1.1 行业背景与业务痛点

近年来，随着中医药在综合医院与专科医院的渗透率提升，中药房调剂窗口 与 住院中药配送 的业务量持续增长。一张处方往往包含十余味乃至数十味饮片，药师需在核对处方抬头（患者、科室、诊断等）无误后，再对每一行明细执行 「应付名称—规格/煎法—实物」 的三元核对。饮片本身具有 非刚性包装、片型厚度不一、色泽随炮制变化 等特点；不同产地、不同批次甚至同一厂家不同季节的原料，也会导致 外观分布漂移。在 同名异物、异物同名、切片相似 等客观因素叠加下，人眼连续作业极易产生 短暂性判断失误。

从管理视角看，一旦发生发药差错，需要回答的问题包括：当时核对的是哪一张处方、第几味药、谁操作、依据是什么、是否曾发现异常。纯人工流程若缺少逐步留痕，往往只能依赖事后回忆与柜台监控，证据链不完整。此外，科室质控与药学部门希望统计 复核正确率、争议药材排行、某类识别模型更新前后的对比，这些均要求 过程数据以结构化形式进入信息系统。

#### 1.1.2 研究目的与工程意义

本课题旨在设计一套 以处方为主线、以逐步图像为证据、以本地深度学习为辅助判别引擎 的中草药智能复核系统，使药师在发药前能够 按行序完成「拍照—识别—比对—必要时上报」 的标准动作，并将结果写入数据库，形成 可追溯、可统计、可协同 的电子记录。系统强调 「辅助决策、人工终审」 的定位：模型输出仅作为参考，发药法律责任仍由持证药师承担，但系统通过 置信度阈值与 needs_review 状态 显式标出存疑步骤，减少「过度自信」与「沉默漏报」。

工程上，本设计选择 Android + FastAPI + SQLite/可迁移关系库 的技术路线：Android 覆盖院内主流移动终端形态；FastAPI 具备异步友好、自动生成 OpenAPI 文档、与 Pydantic 强类型结合等优势，便于与信息科对接联调；数据库层以 schema.sql 为单一事实来源描述领域模型。识图侧采用 local_herb_classifier 产出的 PyTorch 权重，推理在 服务端 GPU/CPU 完成，避免在终端分发大模型与训练数据，符合 数据最小暴露面 原则。

综上，本课题兼具 软件工程完整性（移动端、服务端、数据、运维脚本）与 智能医学信息学应用价值（图像分类、人机协同、质控视图），适合作为毕业设计说明书的主体内容。

### 1.2 国内外研究现状

#### 1.2.1 药房信息化与闭环管理

国外医院药房信息化起步较早，围绕 电子处方（ePrescribing）、条码/RFID 核对、自动发药机与智能药柜 等形成了较成熟的闭环体系；国内在 HIS、EMR、合理用药系统 建设方面也取得长足进展。然而，中药饮片调剂 与 化学药整包装扫码 存在显著差异：饮片往往以 散装称重 形式交付，难以像盒装药一样用 GTIN 条码 一步到位完成核对。因此，行业实践中常见做法是 在 HIS 中记录处方与发药记录，辅以 拍照留档或纸质双签，但 与图像识别、工单协同紧耦合的专用子系统 仍不多见，多由医院信息科以 定制项目 方式集成第三方算法服务。

本课题在信息架构上借鉴 闭环管理 思想：将 复核会话（review_sessions） 作为一次业务闭环的聚合根，其下 会话步骤（session_steps） 与处方明细行一一对应，从而把「过程」拆成可查询、可统计的最小单元。

#### 1.2.2 饮片图像识别与深度学习应用

计算机视觉在 农产品分级、中药材外部品质检测、粉末与饮片分类 等领域已有大量研究。通用做法是：在采集标准化图像（光照、背景、拍摄距离可控）的前提下，使用 卷积神经网络或 Vision Transformer 提取特征并分类。医院场景的特殊性在于：拍摄条件不可完全标准化（柜台玻璃反光、手机握持角度、饮片堆叠），且 类别集合由本院目录与炮制规范共同决定，与公开数据集标签空间不一致。

因此，本课题采用 院内/脱敏数据 + 迁移学习骨干 的路线：在 local_herb_classifier 中提供 ResNet50、EfficientNet‑B2 等实现，通过 train_herb_classifier.py 完成训练、验证与 best_model.pt 导出；在 infer_herb_classifier.py 或 API 内嵌推理模块中保持 与验证阶段一致的预处理。同时，在应用层引入 别名映射、期望药名加权、置信度阈值 等 后处理规则层，以缓解 类别名与处方字符串不完全一致 带来的系统性误差。该「深度模型 + 显式规则」双层结构在医疗 AI 工程实践中较为常见。

#### 1.2.3 移动医疗与前后端分离架构

移动医疗应用需同时满足 易用性、弱网容忍、权限最小化、日志可审计 等约束。Android 在国内医疗机构中仍占较高份额；Jetpack Compose 以声明式 UI 降低界面状态管理的复杂度，并与 Navigation、ViewModel（可扩展）、Material 3 等组件自然衔接。将 重计算与模型权重 部署在服务端，可使终端 APK 体积可控、算法迭代 无需反复发版应用商店，仅需更新服务器侧权重与配置。

前后端分离 还带来 安全边界清晰 的好处：JWT 或未来 OAuth2 token 仅在 HTTPS 通道传输；数据库连接字符串与模型路径保存在服务器环境变量中，不进入客户端二进制。本文第 3 章将据此给出逻辑分层与部署视图。

### 1.3 研究内容与论文结构

全文以 HerbReview 仓库中的 herb_review_android、herb_review_system/api、herb_review_system/database、local_herb_classifier 等目录为事实依据，完成 从需求到详细设计 的说明书级阐述，并与关键实现文件交叉引用。各章安排如下：

- 第 2 章 在业务访谈与表结构反推的基础上，给出 角色权限矩阵、用例清单、功能需求规格、非功能需求（安全、性能、可维护、可观测），并系统介绍 Kotlin/Compose、FastAPI、SQLAlchemy、PyTorch/torchvision、SQLite 等选型理由与版本约束建议。
- 第 3 章 给出 总体架构、逻辑分层、典型部署拓扑、模块边界与依赖方向，说明 为何将识图放在服务端、为何会话与步骤分表、为何科主任能力以视图暴露 等架构级取舍。
- 第 4 章 为全文核心，展开 ER 语义、关键字段与约束、索引策略、主要 REST 资源与状态码约定、识图流水线（预处理—推理—映射—判定—落盘）、Android 界面清单与跨 Tab 状态传递 等细粒度设计。
- 第 5 章 对已完成工作进行归纳，并从 模型持续学习、生产数据库迁移、对象存储、统一认证与消息推送 等维度提出展望。

说明： 按学校模板装订时，开题报告、中期检查、过程记录 等应置于 「毕业设计过程文档」 分册；本文件仅覆盖 毕业设计说明书 主体前半部分。

---

## 第 2 章 系统需求分析与相关技术

### 2.1 业务角色与功能需求

#### 2.1.1 角色与权限模型

系统角色设计以 pharmacists 表中的标志位与职务字段为依据，与 APP_UI_DESIGN.md 中的矩阵一致，可归纳为：

| 能力域 | 普通药师（默认） | 药剂科主任（`is_department_director=1`） |
|--------|------------------|----------------------------------------|
| 登录与个人信息 | ✓ | ✓ |
| 工作台检索处方、继续会话 | ✓ | ✓ |
| 复核：按行序识图、查看结果表 | ✓ | ✓ |
| 提交识别错误工单 | 依赖 can_submit_error_report（默认 1） | ✓ |
| 报错台：查看与复核他人工单 | ✓（含本人提交工单） | ✓ |
| 工作分析：会话汇总、报错时间线 | ✗ | ✓ |

权限约束的工程含义：（1）识别接口 必须校验 会话创建人，防止横向越权对其他药师会话写入识别结果；（2）科主任只读接口 仅返回聚合视图数据，不在客户端暴露可写管理入口（后续若需审批流可单独建模）。

#### 2.1.2 用例与业务流程概述

从用例角度，系统至少覆盖以下 主成功场景（Main Success Scenario）：

1. **UC‑01 登录**：药师输入工号与口令，服务端校验后签发 JWT；客户端在后续请求中携带 `Authorization: Bearer <token>`（开发环境可配合 `X-Dev-Pharmacist-Id`，仅用于本地调试）。
2. **UC‑02 检索处方**：在工作台或复核入口按 **处方号模糊/精确查询**，展示抬头与味数；用户选择进入处方详情。
3. UC‑03 开始复核会话：对选定处方调用 创建会话 接口，服务端生成 UUID 会话主键，并 为每一行 prescription_items 预生成 session_steps 占位行，step_index 与 line_no 对齐，保证「处方—会话—步骤」三者可追溯。
4. **UC‑04 逐步识图**：在步骤 `k` 上，客户端采集图像（相机或相册），将 **Base64** 提交 **`POST /recognition/herb`**；服务端写回 **`llm_recognized_name`、置信度、`match_status`、原始 JSON** 等，并 **将图像落盘** 更新 `image_uri`。
5. **UC‑05 结果总览**：会话内聚合展示 **应付药名、缩略图 URL、识别结果、匹配状态、报错状态**，支持展开查看 `llm_raw_response`。
6. **UC‑06 提交错误工单**：当模型判错或药师认为存在风险时，填写说明并创建 **`error_reports`**；工单在报错台对所有药师可见（产品策略可后续改为「仅当班」）。
7. UC‑07 复核工单：打开工单详情，查看 步骤图与模型输出，选择 确认错误 / 驳回 / 调整采纳药名 并写入 error_report_reviews。
8. **UC‑08 科主任分析**：进入工作分析，按日期/药师筛选，读取 **`director_work_overview`** 与 **`director_error_resolution_timeline`** 对应 API。

上述用例之间存在 时序依赖：UC‑03 必须在 UC‑04 之前；UC‑06 依赖 UC‑04 已产生可引用的 step_id；UC‑08 读取的是历史聚合数据，与实时复核弱耦合。

#### 2.1.3 功能需求规格说明

以下从 功能性（Functional） 角度给出可测试需求条目（节选，完整以 OpenAPI 与 schema.sql 为准）：

FR‑处方与主数据

- **FR‑P1**：系统应支持按处方号查询处方列表，并分页或截断过长结果（具体策略由 API 查询参数定义）。
- **FR‑P2**：处方详情必须返回 **全量 `prescription_items`**，且按 `line_no` 升序，供客户端逐步复核使用。
- **FR‑P3**：`herb_catalog` 可作为饮片参考信息（性状、注意等），在 UI 上以「查阅」方式呈现，避免干扰主流程。

FR‑会话与步骤

- **FR‑S1**：创建会话时必须 **一次性生成与处方行数相等的步骤占位**，`match_status` 初始为 `pending` 或等价默认值。
- **FR‑S2**：会话应维护 **`status`**（`draft` / `in_progress` / `completed` / `cancelled`），与 UI「继续未完成会话」联动。
- **FR‑S3**：PATCH 步骤接口应支持 **人工修订识别结果与备注**，用于模型失败时的兜底录入（若产品启用）。

FR‑识别

- **FR‑R1**：识图请求必须包含 **`session_id`、`step_id`、`image_base64`**，可选 **`expected_herb_name`**；服务端必须验证 **步骤属于该会话且会话属于当前药师**。
- **FR‑R2**：识图成功后必须 **原子更新** `session_steps` 与图像文件：要么同时成功，要么失败回滚数据库写入并删除已写入文件（具体事务边界以实现为准，说明书建议采用「先写临时文件再提交 DB」或 DB 事务内记录路径）。
- **FR‑R3**：响应体应返回 **Top‑K 候选列表** 与 **`match_status`**，供客户端展示「识别：xxx（原始：yyy）」类提示。

FR‑报错与质控

- **FR‑E1**：同一 `step_id` 是否允许多次报错由产品策略决定；当前库结构允许多条 `error_reports`，说明书建议 **前端提示重复** 以避免噪声。
- FR‑E2：复核记录必须包含 decision 枚举 与可选 agreed_herb_name，以支持「调整采纳药名」类结论。

### 2.2 非功能需求

（1）安全性。 生产环境要求：HTTPS 终止、JWT 密钥轮换、禁止开发头鉴权；患者姓名、电话等字段在 UI 上 掩码展示；步骤图像访问应通过 带鉴权的反向代理或短期签名 URL（当前原型为静态挂载 + 会话校验在 API 层，迁移期需在说明书中披露风险）。口令存储推荐使用 Argon2id / bcrypt 哈希，与 schema.sql 中 password_credential 字段设计意图一致。

（2）可靠性与容错。 本地模型推理可能因 CUDA OOM、驱动不匹配、权重损坏 失败，API 应返回 5xx 与结构化 detail.message；客户端应提供 重试与改人工录入 入口。数据库文件锁与并发写问题在 SQLite 原型阶段需限制 写连接池为单线程模式（由 SQLAlchemy 配置实现），迁移 PG 后改为标准连接池。

（3）性能与容量。 典型单步识图包括 解码 Base64、图像解码、GPU 前向、写盘、UPDATE，在 GPU 预热后 目标延迟可设定为 亚秒级至数秒级（视批大小与硬件而定）；说明书建议给出 P95 延迟监控指标。图像目录需配套 清理脚本（仓库提供 cleanup_step_images.py 思路），防止磁盘占满。

（4）可维护性与可移植性。 所有环境相关参数 不得硬编码 于源码，统一由 .env / 容器环境变量 注入；API_V1_PREFIX 与 API_ROOT_PATH 支持反向代理子路径部署。数据库连接 DATABASE_URL 与 SQLITE_PATH 二选一，便于 开发 SQLite、生产 PG 切换。

（5）可观测性。 除 /health 与 /diagnostics/integration 外，建议在运维层收集 Uvicorn 访问日志、模型加载日志、识图耗时直方图；对科主任视图查询可记录 慢 SQL 以优化索引。

（6）合规与伦理。 界面显著位置提示 「辅助决策，最终以人工复核为准」；对模型输出避免使用「确诊」「百分百」等措辞；研究数据若涉及真实患者，须通过 伦理审查与脱敏。

### 2.3 相关技术简介

（1）Android 与 Jetpack Compose。 Kotlin 语言具备 空安全、协程、扩展函数 等特性，适合编写网络与 UI 并发逻辑。Compose 通过 @Composable 函数描述界面，状态提升（state hoisting）使 工作台 → 复核 Tab 的「待启动处方 ID」等跨区参数易于传递。Material 3 提供 动态配色与深色模式 能力，与 HerbReviewTheme 中自定义色板结合，可形成一致的院内应用风格。

（2）FastAPI 与 Pydantic。 FastAPI 基于 Starlette 与 Python 类型提示，自动生成 OpenAPI 3 文档，便于与 Android Retrofit / 手写 DTO 对齐字段命名。Pydantic v2 模型用于 请求体验证与响应序列化，可在编译期前捕获大量字段错误。

（3）SQLAlchemy 与 SQLite。 ORM 层将 review_sessions、session_steps 等映射为 Python 对象，配合 Alembic（若引入）可做版本化迁移。SQLite 适合 单机原型与演示，但不擅长高并发写；说明书明确 生产迁移 PostgreSQL 的路径。

（4）PyTorch 与 torchvision。 local_herb_model 使用 torch.load 读取检查点，构建与训练时相同的 resnet50 或 efficientnet_b2 骨干，替换分类头输出维度为 len(classes)。推理阶段使用 torch.inference_mode() 与 softmax 获取概率向量，再 topk 得到候选集合。Windows 环境下需注意 CUDA DLL 搜索路径，仓库中 windows_cuda_torch_dlls.py 等脚本可作为部署备忘。

（5）数据导入与演示。 import_from_excel.py 将 Excel 三表数据导入 SQLite，保证 药师—处方—明细—目录 主数据一致；seed_director_demo.py 用于生成科主任演示流水，便于答辩演示。

---

## 第 3 章 系统总体设计

### 3.1 设计原则与架构选型

（1）前后端分离与单职责。 表现层仅关心 人机交互与本地缓存；应用层（HTTP 路由）负责 认证、参数校验、HTTP 语义；领域服务层封装 用例级操作（如「创建会话并批量插入步骤」）；持久层屏蔽 SQL 方言差异。识图子系统进一步拆为 「解码与预处理」「模型前向」「业务规则融合」「文件存储」 四个子步骤，便于单元测试与替换骨干网络。

（2）领域驱动与表结构稳定。 以 review_sessions + session_steps 为聚合：会话承载 业务过程元数据（谁、何时、对哪张处方、状态机），步骤承载 细粒度证据（图像 URI、识别文本、判定）。表名、字段名尽量与 Excel 导入列 及 院内口头称谓 对齐，减少产品、药学、信息科之间的沟通摩擦。

（3）隐私优先与本地推理。 饮片图像可能间接反映 患者用药信息（与处方关联），故推理默认在 院内服务器 完成；不在公网调用第三方识图 API（本文档口径下不展开云方案）。HERB_LOCAL_MODEL_DEVICE 支持 auto/cuda/cpu，便于在 机房 GPU 服务器 与 边缘工位机 CPU 之间切换。

（4）可演进性。 API 使用 /api/v1 前缀，为未来 v2 引入多模态输入（文本+图像）或流式解释 预留空间；静态资源路径 /static/herb-step-images 与业务 API 分离，便于迁移到 Nginx 直出或对象存储 CDN。

### 3.2 逻辑分层与部署视图

#### 3.2.1 逻辑分层

```mermaid
flowchart TB
  subgraph client [Android 客户端]
    UI[Compose UI]
    NET[HerbReviewRemote / Retrofit]
  end
  subgraph server [FastAPI 服务]
    R_AUTH[auth 路由]
    R_RX[prescriptions 路由]
    R_SES[review_sessions 路由]
    R_REC[recognition 路由]
    R_ERR[error_reports 路由]
    R_ANA[analytics 路由]
    R_DIA[diagnostics 路由]
    S_REC[local_herb_model 服务]
    S_IMG[step_image_store 服务]
    ORM[SQLAlchemy ORM]
  end
  subgraph data [数据与文件]
    DB[(SQLite / PostgreSQL)]
    FS[步骤图像目录]
  end
  UI --> NET
  NET --> R_AUTH
  NET --> R_RX
  NET --> R_SES
  NET --> R_REC
  NET --> R_ERR
  NET --> R_ANA
  NET --> R_DIA
  R_REC --> S_REC
  R_REC --> S_IMG
  R_AUTH --> ORM
  R_RX --> ORM
  R_SES --> ORM
  R_ERR --> ORM
  R_ANA --> ORM
  ORM --> DB
  S_IMG --> FS
```

#### 3.2.2 部署视图（文字说明）

单机一体化部署（实验/科室试点）： 在一台 Windows/Linux 服务器上安装 Python 虚拟环境，运行 Uvicorn；SQLite 文件与图像目录位于 同一数据盘；Android 终端通过 局域网 IP:8000 访问。该形态 成本低、运维简单，适合毕业设计与院内 PoC。

分层部署（生产推荐）： PostgreSQL 独立实例；API 多进程 + Nginx 反向代理 + TLS；静态图片迁移至 MinIO/S3 并由 签名 URL 访问；GPU 节点 仅暴露内网识图服务（若未来将推理拆分为独立微服务）。Android 端仍只需 baseUrl 指向网关域名。

推理侧资源规划： local_herb_model 在进程启动时若检测到有效 HERB_LOCAL_MODEL_PATH，可执行 预热（warmup） 以避免首请求触发 CUDA kernel 编译导致超时；说明书建议在运维手册中写明 显存占用峰值 与 并发上限。

### 3.3 功能模块划分

下表按 后端路由包 与 客户端屏 对照说明职责边界：

| 模块 | 主要职责 | 典型依赖 |
|------|-----------|----------|
| `auth` | 登录、刷新（若实现）、`/me` | JWT 密钥、密码哈希服务 |
| `pharmacists` | 药师资料维护（若开放） | RBAC |
| `prescriptions` | 处方检索与详情 | 主数据索引 |
| review_sessions | 会话 CRUD、步骤 PATCH、与处方行绑定 | 事务、ORM |
| `recognition` | 识图入口、写回步骤、触发落盘 | `local_herb_model`、磁盘 IO |
| `error_reports` | 工单与复核写入 | 外键到 `session_steps` |
| `analytics` | 科主任只读查询 | SQL 视图 |
| `diagnostics` | 集成自检 | DB 连接 |
| Android `WorkbenchScreen` | 搜索处方、继续会话 | `GET prescriptions`、`GET review-sessions` |
| `ReviewHomeScreen` | 会话流、拍照、识别提示 | `POST recognition/herb` |
| `ErrorInboxScreen` | 工单列表与详情 | `error-reports` API |
| `DirectorAnalyticsScreen` | 汇总卡片与表格 | analytics API |

横切关注点： CORS 由 CORSMiddleware 配置；鉴权依赖 CurrentPharmacistId 从 JWT 或开发头解析；时间戳 统一使用 SQLite 兼容文本或迁移后 timestamptz。

---

## 第 4 章 系统详细设计

### 4.1 数据模型与数据库设计

#### 4.1.1 概念模型与实体关系（文字版 ER）

核心业务可抽象为下列 实体 与 关系（基数在括号内给出）：

- **药师 `pharmacists`（1）** —发起— **复核会话 `review_sessions`（N）**  
- **处方 `prescriptions`（1）** —被选中— **复核会话（N）**（业务上常约束为「一会话对应一张处方」，由应用层保证）  
- **处方明细 `prescription_items`（N）** —对应— **会话步骤 `session_steps`（N）**（通过 `prescription_item_id` 外键或 `expected_herb_name` 冗余）  
- **会话步骤（1）** —可触发— **错误工单 `error_reports`（0..N）**  
- **错误工单（1）** —包含— **复核结论 `error_report_reviews`（N）**  

设计意图： 将 「过程数据」（会话、步骤、识别）与 「主数据」（药师、处方、目录）分离，便于 归档、脱敏、冷热分层存储。

#### 4.1.2 核心表字段说明（节选）

pharmacists：除基本人事信息外，is_department_director 与 can_submit_error_report 为 INTEGER 0/1 与 CHECK 约束组合，避免脏数据；employee_id 唯一，用于登录名。

prescriptions / prescription_items：prescription_no 唯一；明细表 UNIQUE(prescription_id, line_no) 保证行号稳定——这是 逐步复核 UI 的排序基准。

review_sessions：id 使用 TEXT UUID，便于客户端生成与离线缓存（若扩展）；status 使用 CHECK 限制枚举；created_by_pharmacist_id 外键到药师。

session_steps：关键字段包括 step_index（从 1 连续递增）、expected_herb_name（冗余展示字段）、image_uri（静态 URL 或相对路径）、llm_recognized_name / llm_confidence / llm_raw_response（承载模型输出与审计）、match_status（业务判定四态）、reviewer_comment（可写入 local_torch auto 等短标记）。UNIQUE(session_id, step_index) 防止重复步骤行。

error_reports / error_report_reviews：error_reports.status 表达工单生命周期；decision 三枚举覆盖 确认 / 驳回 / 调整 业务语义。

#### 4.1.3 视图与只读分析

director_work_overview：以会话为粒度，使用子查询聚合 session_steps 各 match_status 计数 及 error_reports 条数，输出 处方号、发起人、起止状态 等，用于 科主任首页卡片与列表。

director_error_resolution_timeline：以 错误工单 + 复核记录 为主轴 LEFT JOIN 步骤与处方，形成 时间线型宽表，便于前端按时间排序渲染「上报 → 复核 → 结论」。

#### 4.1.4 索引与性能建议

除主键外，建议关注：**`session_steps(session_id)`**、**`error_reports(status, created_at)`**、**`review_sessions(created_at)`**、**`prescriptions(prescription_no)`**（若查询频繁）。大表迁移 PostgreSQL 后，可对 **`llm_raw_response`** 考虑 **TOAST 压缩** 或 **拆表存审计明细**，避免单行过大影响缓存。

### 4.2 服务端 API 设计

#### 4.2.1 约定与横切行为

- **Base path：** `/api/v1`（可通过 `API_V1_PREFIX` 调整）。  
- **认证：** `Authorization: Bearer`；开发模式 **`DEV_ALLOW_HEADER_AUTH=1`** 时允许 `X-Dev-Pharmacist-Id`（**严禁生产开启**）。  
- **错误体：** FastAPI `HTTPException.detail` 可为 **字符串** 或 **结构化 dict**，客户端应统一解析 `message` / `error` 字段。  
- **分页：** 列表型接口若未实现分页，说明书建议 **后续增加 `page/size`** 并默认上限保护。

#### 4.2.2 主要端点一览（示例）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/auth/login` | 工号+密码换 JWT |
| GET | `/auth/me` | 当前药师资料 |
| GET | `/prescriptions` | 条件查询处方列表 |
| GET | `/prescriptions/{id}` | 抬头 + items |
| POST | `/review-sessions` | body 含 `prescription_id`，创建会话及步骤 |
| GET | `/review-sessions/{id}` | 会话详情含 steps |
| PATCH | `/review-sessions/{id}/steps/{stepId}` | 人工修订识别结果等 |
| POST | `/recognition/herb` | Base64 识图并写回 step |
| POST | `/error-reports` 等 | 工单创建（以 OpenAPI 为准） |
| POST | `/error-reports/{id}/reviews` | 复核结论 |
| GET | `/analytics/...` | 科主任只读 |
| GET | `/diagnostics/integration` | DB + 视图自检 |
| GET | `/health` | 进程存活 |

#### 4.2.3 识别接口请求/响应要点（逻辑设计）

**请求体关键字段：** `session_id`、`step_id`、`image_base64`、可选 `expected_herb_name`。其中 **`expected_herb_name` 强烈建议由客户端传入当前行应付名**，以启用 **期望药名加权** 策略，减少 Top1 与业务真值不一致时的误报。

**响应体关键字段：** `provider`（`local_torch`）、`recognized_name`（映射后首选）、`original_name`（映射前 Top1 类名）、`confidence`、`match_status`、`candidates[]`、`raw_response`（字典，含 backbone、各候选概率等）。

### 4.3 识别与图像存储设计

#### 4.3.1 模型加载与线程安全

`local_herb_model` 采用 **模块级全局缓存 + `threading.Lock`**：首次请求时 **`ensure_local_model_loaded()`** 在锁内执行 **`torch.load`**、构建网络、`load_state_dict`、`model.eval()`，并记录 **`_CLASSES`、`_BACKBONE`、`_DEVICE`**。该模式在 **Uvicorn 多 worker** 部署下表现为 **每进程一份模型副本**——说明书应提示运维根据 **显存** 设置 worker 数。

#### 4.3.2 预处理与推理一致性强约束

训练脚本在验证阶段使用的 **`Resize / CenterCrop / Normalize`** 必须与推理 **`_val_transform(backbone)`** 完全一致，否则会出现 **域偏移导致置信度虚高/虚低**。EfficientNet‑B2 分支使用 **260×260 中心裁剪** 等参数时，必须与 checkpoint 中记录的 **`backbone` 字段** 同步。

#### 4.3.3 判定逻辑（业务规则层）

在得到 **映射后的 Top‑K 候选 `(mapped_name, score)`** 后，系统依次考虑：

1. **映射为空**：若别名过滤后无候选，则 **`match_status = pending`**，提示人工。  
2. **与期望名等价**：若 `herb_names_equivalent(mapped, expected)` 为真，则 **`correct`**。  
3. **置信度低于阈值 `recognition_needs_review_below_confidence`**：则 **`needs_review`**，即使与期望名不一致也可能先进入存疑（策略可配置）。  
4. **与期望名不等价且置信度不低**：则 **`incorrect`**。  
5. **期望药名加权**：若期望名出现在候选中且分数与 Top1 差距在 **`recognition_expected_boost_delta`** 容忍范围内，则 **提升该候选为最终输出**，以贴合业务「处方应付即强先验」。

上述规则应在说明书中以 **伪代码或决策表** 形式留档，便于药学与信息科联合评审。

#### 4.3.4 图像落盘与静态访问

`save_step_image_from_base64` 在完成 **Base64 规范化** 后解码为字节流，按 **`YYYY/MM/DD`** 创建子目录，生成 **不易冲突的文件名**，返回 **`/static/herb-step-images/...` 相对 URI**；数据库更新 **`session_steps.image_uri`**。同一步骤重复识图应 **删除旧文件** 以避免隐私残留与磁盘浪费——具体删除策略见 `step_image_store` 实现与 `cleanup_step_images.py` 脚本说明。

### 4.4 Android 客户端界面与流程设计

#### 4.4.1 信息架构与主导航

`MainShell.kt` 以 **底部四 Tab** 组织信息架构：**工作台**（入口与任务恢复）、**复核**（主业务流）、**报错台**（协同）、**我的**（账号、外观、科主任入口）。该结构符合 **「高频动作浅层可达」** 的交互原则。

#### 4.4.2 关键界面职责

- **登录页：** 收集工号/密码，演示账号快捷入口（原型）；成功后写入 **`PharmacistSession`**。  
- **工作台：** **搜索处方**、展示未完成会话卡片、将 **`prescription_id` 或 `session_id`** 通过状态传递给复核 Tab。  
- **复核首页/流：** 展示 **当前步骤应付药名**、**拍摄区**、**识别结果提示**、**上一步/下一步**；在远程模式下调用 **`HerbReviewRemote.recognizeHerbByImage`** 后 **重新拉取会话** 刷新 `remoteFlow`。  
- **结果总览 / 历史：** 以表或卡片展示 **每步状态**，支持跳转 **报错** 或 **回看大图**。  
- **报错台：** 列表 + 详情 + **步骤截图异步加载**（Coil/自建占位）。  
- **科主任页：** **汇总指标 + 时间线** 双屏或分 Tab；支持日期筛选（若 API 提供查询参数）。  
- **我的：** 主题 **明/暗/跟随系统**；科主任显示 **工作分析** 菜单项。

#### 4.4.3 跨模块状态与联调

`MainShell` 使用 **`rememberSaveable`** 保存 **`tabIndex`、`resumeSessionId`、`pendingStartPrescriptionId`** 等，以支持 **工作台发起 → 复核 Tab 自动聚焦** 的跨 Tab 协作。`local.properties` 中 **`herbApi.baseUrl`** 指向 **`http://10.0.2.2:8000`**（模拟器访问宿主机）或实际服务器域名；**自检卡片** 解析 `diagnostics/integration` 的 JSON steps 并以颜色区分成功/失败项。

#### 4.4.4 异常与弱网体验（设计建议）

说明书建议客户端在 **识图请求超时** 时提供：**重试、降低分辨率重拍、切换人工 PATCH** 三选一；在 **401** 时统一跳转登录并清理本地 token；在 **5xx** 时展示 **`detail.message`** 的用户可读版本。

---

## 第 5 章 总结与展望

### 5.1 工作总结

本文围绕 中草药智能复核 这一具体医院信息学问题，完成了从 业务背景 → 需求规格 → 总体架构 → 数据库与接口详细设计 → Android 交互设计 的完整说明书链条，并以仓库工程 HerbReview 为对照对象，将 抽象设计 与 可运行原型 对齐说明。主要成果可归纳为五点：

第一，明确了以处方行序为主线的复核过程模型，通过 review_sessions + session_steps 将「一次发药前核对」拆解为可持久化的逐步记录，使 证据链 从「柜台口头确认」进化为「图像 + 模型输出 + 人工状态」的多源互证结构。

第二，给出了本地深度学习识图的可落地方案：以 local_herb_classifier 为训练与导出载体，以 local_herb_model 为推理入口，以 别名映射 + 置信度阈值 + 期望药名加权 为业务黏合层，使 模型输出空间 与 处方语言空间 可在工程上对齐。

第三，设计了多药师协同的报错与复核闭环，将识别不确定性从「个人经验」转化为 工单化流程，为后续接入 消息推送、SLA 考核、药师绩效统计 提供了数据基础。

第四，兼顾科主任视角的只读监管，通过 SQL 视图 + analytics API 将会话级指标与错误处理时间线暴露为可查询资源，符合 「数据分析与业务操作分离」 的治理思路。

第五，在客户端侧落实了可联调的工程细节（baseUrl、自检、跨 Tab 状态传递、Compose 导航），降低了 信息科、药学、开发方 三方联调沟通成本。

### 5.2 不足与展望

尽管当前原型已覆盖主流程，距离 **生产级院内上线** 仍有差距，说明书如实记录以下不足与改进方向：

**（1）身份与权限体系。** 原型阶段密码策略、账户锁定、设备绑定、双人复核等 **企业安全控制** 尚未系统化；后续应接入 **LDAP / 企业微信 / OAuth2**，并引入 **刷新令牌、角色权限中间件、审计日志表**。

**（2）数据与文件基础设施。** SQLite 适合演示但在 **高并发写、备份容灾** 方面不足；步骤图像本地目录在 **冗余与跨机访问** 上受限。展望迁移至 **PostgreSQL + 对象存储 + 定期生命周期策略**，并考虑 **敏感图片加密存储**。

**（3）模型与数据闭环。** 当前类别空间与样本分布仍可能 **偏离真实柜台分布**；后续应建立 **持续标注与难例回流机制**（active learning），引入 **混淆矩阵驱动的类别合并/拆分策略**，并探索 **可解释性方法**（Grad-CAM 等）辅助药师理解模型关注区域——注意临床展示需经过 **医学伦理与界面可用性** 评审。

**（4）协同与通知。** 报错工单仍依赖 **主动刷新列表**；可引入 **WebSocket / FCM / 院内消息总线** 做事件通知，并增加 **指派、加急、超时提醒** 等工作流特性。

**（5）标准与测评。** 可与 **院内药事管理制度** 对齐，制定 **上线前测评集与指标**（Top‑1、宏平均 F1、Calibration 等），并建立 **版本化模型注册表**（权重文件哈希、训练数据集版本、评估报告路径）。

---

## 参考文献（示例，请按 GB/T 7714 与学院要求统一格式）

[1] 国家药典委员会. 中华人民共和国药典（一部）[M]. 北京：中国医药科技出版社，2020.  
[2] 国家卫生健康委员会. 医疗机构处方审核规范[S]. 2018.  
[3] MARTIN R C. Clean architecture: a craftsman's guide to software structure and design[M]. Boston: Prentice Hall, 2017.  
[4] PASZKE A, et al. PyTorch: an imperative style, high-performance deep learning library[C]//Advances in Neural Information Processing Systems 32. Curran Associates, Inc., 2019: 8024-8035.  
[5] HE K, ZHANG X, REN S, et al. Deep residual learning for image recognition[C]//Proceedings of the IEEE Conference on Computer Vision and Pattern Recognition (CVPR). 2016: 770-778.  
[6] TAN M, LE Q. EfficientNet: rethinking model scaling for convolutional neural networks[C]//Proceedings of the 36th International Conference on Machine Learning (ICML). PMLR, 2019: 6105-6114.  
[7] FASTAPI DOCUMENTATION[EB/OL]. [2026-05-06]. https://fastapi.tiangolo.com/  
[8] ANDROID DEVELOPERS. Jetpack Compose[EB/OL]. [2026-05-06]. https://developer.android.com/jetpack/compose  
[9] FIELDING R T. Architectural styles and the design of network-based software architectures[D]. Irvine: University of California, Irvine, 2000.  
[10] 中国医院协会信息专业委员会. 医院信息化建设相关应用指引（以院内最新文件为准）[M/OL].  

---

## 致　谢

本设计说明书在撰写过程中得到了指导教师在 选题边界、工程表达规范、医院场景合理性 等方面的悉心指导，使笔者能够将课堂所学的 软件工程、数据库、移动开发、机器学习 等知识串联为完整方案。感谢学院与实验室提供的实践条件与查阅资料便利；感谢开源社区在 Kotlin、FastAPI、PyTorch 等生态上的持续贡献，使复杂系统得以快速原型化。由于笔者经验与篇幅所限，文中对 生产运维、法规细节、临床流程差异 的覆盖仍可能不周，恳请各位评审老师批评指正。

---

## 附录 A　主要缩略语表

| 缩写 | 英文全称 | 中文含义 |
|------|-----------|----------|
| API | Application Programming Interface | 应用程序接口 |
| JWT | JSON Web Token | 一种紧凑的令牌格式，常用于 REST 鉴权 |
| ORM | Object-Relational Mapping | 对象关系映射 |
| OSS | Object Storage Service | 对象存储服务 |
| HIS | Hospital Information System | 医院信息系统 |
| EMR | Electronic Medical Record | 电子病历 |
| REST | Representational State Transfer | 表述性状态转移（一种架构风格） |
| GPU | Graphics Processing Unit | 图形处理器，常用于深度学习推理加速 |
| UUID | Universally Unique Identifier | 通用唯一识别码 |

---

## 附录 B　核心数据项说明（节选）

| 字段/视图列 | 含义说明 |
|---------------|----------|
| `review_sessions.id` | 会话主键，建议使用 UUID 文本 |
| `session_steps.step_index` | 与处方 `line_no` 对齐的步骤序号 |
| `session_steps.match_status` | `pending` 未判定；`correct` 与应付一致；`incorrect` 不一致且置信不低；`needs_review` 存疑 |
| `director_work_overview.step_correct` | 该会话中 `match_status='correct'` 的步骤计数 |
| `director_error_resolution_timeline.reviewed_at` | 复核记录时间，用于时间线排序 |

---

**（正文止于此处；其后「毕业设计过程文档」请仍使用学校原模板，勿合并进本说明书装订要求时以学院通知为准。）**
