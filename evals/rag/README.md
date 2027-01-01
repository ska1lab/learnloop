# M3 独立 RAG 评测资产（E10 / #104）

## 本地人工评测工作台（#157）

在 `evals/rag` 运行 `python workbench.py`，浏览器打开 `work/trial.html`。此后可直接双击这个文件。固定选取 10 道候选题覆盖 8 类题型，方便体验操作，不能据此推断整体成绩。试评不会封存或迁移到正式审核。

- 左右对照答案与原文。黄色仅表示按标点切分后未逐字匹配。展开资料全文可检查上下文、同义说法与历史版本。
- A 确认试评或评分，S 存疑，D 跳过，← 上一题。输入备注后按 Esc 退出输入框。点击「查看待处理」集中复核。计时在页面隐藏或静置超过 90 秒时暂停。
- 进度依赖当前浏览器的本地存储。使用同一浏览器、路径和普通窗口，避免多标签同时操作。导出 JSON 仅作记录，不支持导入恢复。请将含题目或评审信息的文件留在本机，公开时只提交脱敏汇总。

### 4A 正式审核

人工审核人使用自己的代号运行 `python workbench.py audit --reviewer R01`。首次复制到 `work/formal-data`，以后复用该目录。保持终端开启，完成后 Ctrl+C 停止本机服务。只有逐题点击并确认才会调用封存函数。改题前停止服务，按原有规则修订副本并重新校验。已封存题的内容变更会使封存失效。争议及决定写入备注并导出保存。

完成后运行 `python -m rag_eval validate work/formal-data --require-verified`。4B 应继续使用同一份已核验的副本，冻结后不能修改。复制或更换机器时同时保留导出的复核记录。

### 4C 匿名评分

本轮按 [#157](https://github.com/ska1lab/learnloop/issues/157) 的新方案执行。打开 `work/J02-sample/4C.html`，页头应为「32 条人工抽评」。如需重新生成，使用原始 `work/J02-review/formal.jsonl` 与锁定的 `work/J02-sample/receipt.json`。

```powershell
python workbench.py sample --reviewer R01
```

抽样由 `rag_eval/paired.py` 执行。按相同问题组成两组回答，剔除任一端技术失败的配对。使用固定种子 `157-J02-v2`，对每类按 [种子, 题型, 题干] 的紧凑 UTF-8 JSON 做 SHA-256 升序排序，取前两题的两组回答。再按 [种子, "order", 匿名编号] 同法排序。样本指纹按递归键排序的紧凑 JSON 计算。抽评人员只接收页面，不接收映射或机器结果。

按参考答案判断三项分数，按本轮证据判断主张与引用。没有提供证据时，有事实主张的回答仍需计数，支持数为零。纯拒答可点「没有事实主张」。快捷按钮可逐项改回。确认 32/32 后导出 `LearnLoop-sample32-*.json`，保留原始文件，人工记录核验锁定之前不解盲。

冻结题库的 `rubric.json` 保留历史文件与指纹。新方案沿用量表，替换全量人工及第二人复评流程。下文的 `blind`、`primary/secondary` 与单组 CLI 示例仅用于旧协议。当前机器评分独立标记为 `source=machine`，不能作为人工评分传入旧工具。

工作台的 4B 输入约定为 UTF-8 JSONL，每行只含以下字段，共 160 条。旧草稿包和单组 CLI 输出无法直接使用。

- `label`（BLIND-001 至 BLIND-160）、`type`（原题型）、`question`、`prior_turns`（role 和 content）、`reference_answer`、`required_points`、`forbidden_content`、`grading_notes`。
- `status`、`candidate_answer`（COMPLETED 为回答文本，技术失败为 null）、`evidence`（本轮可核查证据字符串数组）、`citations`（带对应原文和位置的引用字符串数组）。生成端必须脱敏，保留业务拒答文本，不得加入组别、模型或运行标识。

导出的 `records[].score` 保存匿名评分，未完成项没有 score。4D 交接须验证 `complete=true`、包与样本指纹、32 个编号、计数范围、独立记录的文件哈希及锁定状态。对共同适用的分数统计一致率和线性加权 κ，另列拒答分类、主张与引用计数差异。完整导出不能直接传给 `review-ingest`。保留原始判断和争议决定，不按分歧挑选结果。

本目录是 M3-E10 的**离线、独立评测包**：自编资料、候选题集、标准证据、人工评分模板和只用 Python 标准库的评测程序。它对应验收 J01–J02，不进入后端 JAR、Flyway 迁移、演示数据初始化、教师 Web、学生 H5 或线上问答路径。

## 边界

- 不导入 `backend/` 代码，不读写 PostgreSQL/Redis，不读取 `.env`，不携带模型 SDK、HTTP 客户端、凭据或真实供应商响应。
- 只读本目录传入的本地文件；`work/` 由局部 `.gitignore` 忽略，少量脱敏且可复核的正式结果由 E11 归档。
- 命名空间固定为 `E10-*`；校验器拒绝 `smoke` 标识。M3 核心演示的 5 份资料与 20 个冒烟用例不在本数据集中。
- 资料、课程代号和题目均为纯虚构草稿，不复制教材、论文或真实私人问答。
- **人工核验门禁**：当前 120 道题全部为 `draft`（`verified=0`）。智能体生成的内容不能冒充人工标注；正式评分、冻结和测试集运行会拒绝草稿。只有人工核验者逐题运行 `seal-annotation` 并绑定当前内容哈希后，题目才计作正式标注。任何题目内容一改，原封存即失效。

## 目录

```text
evals/rag/
  rag_eval/                 # 离线工具；仅 Python 标准库
  data/
    materials/manifest.json # 24 份资料 / 26 个版本 / C1–C4 / 五种格式
    materials/E10-Mxx/      # source.md 权威文本 + 可上传的 PDF/PPTX/DOCX/TXT/MD
    questions.jsonl         # 120 道候选草稿（8 型）
    splits.json             # 冻结的题族→调参/测试划分与目标计数
    rubric.json             # 人工评分口径
    review-template.csv     # 人工评分表表头
  tests/                    # 固定合成 TEST 样例与单元测试
  work/                     # 本地临时输出（不提交）
```

## 数据口径

- **资料**：24 份纯虚构中文资料，覆盖 C1《数据库原理·软件1班》、C2《数据库原理·软件2班》（同名不同班规则，用于隔离与冲突对照）、C3《Java 程序设计》、C4《数据结构》；格式覆盖 PDF、PPTX、DOCX、TXT、Markdown。`E10-M03` 与 `E10-M22` 有 `v1`/`v2` 版本差异。每个版本提供 `source.md` 权威文本与实际格式导出件；校验器核对清单中的 `source_sha256`、`sha256` 以及 `format` 与导出件扩展名一致。
- **题目**：120 道，按冻结分配：单片段事实 25、概念解释 20、多证据综合 15、实验/表格/代码应用 10、多轮追问 10、部分依据 10、无依据 20、冲突/版本 10。每题记录课程、身份、范围、难度、必要前文、预期结果、参考答案、必答知识点、禁止内容、判分说明、标准证据、事实键和标注内容哈希；候选集含教师/学生身份与全课程/指定资料范围。`no_evidence` 与 `partial_evidence` 额外带 `absence_check.absent_terms`，校验器确认这些术语确实未出现在相应课程或指定资料的当前文本中。
- **标准证据**：`material_id + version + location + quote`（可带 `alternatives` 等价出处）。从未使用切片或 chunk 标识；校验器要求引文出自声明版本的权威文本，资料属于本题课程，版本为资料的当前（清单末项）版本，且在 `scope.mode=material` 时属于题目限定范围。匹配时把检索/最终证据文本规范化后定位到权威文本区间，与标准证据区间有正重叠即命中；重复命中只计一次，等价出处只计一项。
- **观测文本**：运行记录中 `retrieval.candidates[].text` 与 `retrieval.final_evidence[].text` 必须只放切片 `content` 原文，不要把标题、`contextPrefix` 或合成头部拼接到 `text`；报告中的 `retrieval_diagnostics.unmatched_observations` 与 `unmatched_question_ids` 会统计无法在声明版本权威文本中定位的观测文本，便于 E11 发现前缀污染或版本错配。
- **划分**：`splits.json` 冻结每个题族（`series_id`）只属于 `tuning` 或 `test`，当前 40/80；同一 `fact_key` 若出现在两个划分即失败。跨班/跨版本共享同一规范化证据引文的同事实族必须落在同一划分；非 `no_evidence` 题目的规范化参考答案不得重复；校验器同时拒绝跨划分的题面近重复（规范化字符二元组 Jaccard ≥ 0.90）与参考答案近重复（≥ 0.40），并核对题型、课程与难度的调参分层计数和题干规范化后不得重复。语义上的同事实不同措辞仍应由题目作者显式共享 `series_id` 或 `fact_key`。正式不得先跑测试集再调参；冻结参数后才可用测试集。
- **标注**：`annotation.status=draft|verified`。`verified` 需要非空 `verified_by`、带时区的 `verified_at`、与当前内容一致的 `verified_content_sha256`。

## 离线工具

要求 Python 3.11+（本机验证 Python 3.15），无第三方依赖。以下命令在 `evals/rag` 下执行。

```bash
# 候选数据校验：结构、24 份资料/哈希/格式、120 题、40/80、同事实族防泄漏与当前版本证据引文
python -m rag_eval validate data

# 正式门槛当前必然失败：提示 verified=0，草稿不能进入正式集
python -m rag_eval validate data --require-verified

# 全量单元测试（固定 TEST 样例）
python -m unittest discover -s tests -t . -v

# 编译检查
python -m compileall -q rag_eval tests
```

> **合并前门禁**：仓库 CI 当前未包含本目录；改动 `evals/rag/` 的改动合并前必须在 `evals/rag` 运行上述单元测试、`validate data` 与编译检查，并在 PR 或验收记录中写明实际命令和结果。

### 评分（`score`）

```bash
python -m rag_eval score data runs.json [--reviews reviews.json] \
  [--group course_rag|plain_model] [--freeze frozen.json] [--out report.json]
```

- run/人工评分记录格式以 `tests/fixtures/sample_runs.json`、`tests/fixtures/sample_reviews.json` 为准。
- 检索指标：Hit@5、Recall@12、最终证据召回率、MRR@12；按题计算后取宏平均，同时报告适用数、分子、分母与失败题号；无适用样本时为 `null`（“无数据”），不是 0。`course_rag` 组中已完成且有标准证据的题若缺少 `retrieval`、`candidates` 或 `final_evidence`，按该项 0 分计入适用集并写入失败题号，不会静默移出分母；`plain_model` 组不要求检索字段。逐题指标的 `failures` 列出未得满分的题目：MRR 中未在 rank 1 命中（逐题值 < 1.0）即列入；引用结构有效率、引用位置准确率与虚构引用按题记录失败题号，同一题存在多条失败引用时题号去重不重复列出。
- 回答指标：正确性/相关性/完整性（0–2）、忠实度、引用结构有效率、实质性回答附引用率、引用位置准确率、引用内容支持率、虚构引用、无依据正确拒答率、错误拒答率、部分依据正确处理率、业务不可用率、故障误判。`INSUFFICIENT_EVIDENCE` 与 `NO_AVAILABLE_MATERIAL` 在依据充分题上计入错误拒答；`INDEX_NOT_READY`、`INDEX_REBUILD_REQUIRED`、`EVIDENCE_CHANGED`、`MODEL_UNAVAILABLE` 不计入错误拒答分母，单列 `business_unavailable_rate` 与失败题号。技术失败/超时/取消单列，不进入拒答分母，也不当作业务拒答。
- 人工评分按 `rubric.json`：`correctness`/`relevance`/`completeness` 为 0–2；无依据题三项填 `null`；`supported_claims/total_claims`、`supported_citations/reviewed_citations` 为人工计数。每题恰好一名 `primary`，可追加 `secondary` 复核；工具报告复评比例与分歧字段。评分记录必须带 `group`、`split` 和非空 `run_id` 并匹配当前 run bundle；评审对象不在本次运行题集、划分/分组不符、run_id 不一致或缺失/空白时直接拒绝。生成评审包和回收评分时同样拒绝缺失/空白 `run_id`。
- 正式门槛：`score` 要求全部题目已人工封存且只包含单一划分；测试集报告必须提供与当前数据指纹一致的 `--freeze` 快照。

### 匿名人工评分

```bash
# 生成打乱顺序、不含 run_id/分组的题包和独立映射；seed 固定可复现
python -m rag_eval review-packet data runs.json --seed 20261228 \
  --out work/packet.jsonl --mapping-out work/packet-mapping.json
# 人工填好 reviewer/role/评分字段后，把 label 解析回 question_id
python -m rag_eval review-ingest --packet work/packet.jsonl \
  --mapping work/packet-mapping.json --out work/reviews.json
```

映射文件保留每个标签对应的 `run_id`、`group` 与 `split`，回收后的评分记录一并保留并在 `score` 时校验；`reviewer` 首尾空白会被去除。人工复核者只拿题包，不拿映射文件；至少 20% 已评分样本由第二名评价者复评并在 `review.disagreements` 中记录处理。

### 参数冻结与对照

```bash
# 仅在已人工核验的调参题上冻结选定参数；同路径同内容幂等，不同内容拒绝覆盖
python -m rag_eval freeze data --params work/params.json --out work/frozen.json

# 汇总已保存评分报告，不替代完整原始结果
python -m rag_eval compare report-tuning.json report-test.json --out work/compare.json
```

冻结快照记录数据指纹（整个 `data/` 目录）与参数；数据或参数改动会导致测试集 `--freeze` 校验失败。

### 预算停止（库接口）

`rag_eval.budget.run_with_budget(requests, transport, estimator, max_calls=..., max_cost=..., price=...)` 是供 E11 真实运行器复用的守护逻辑，本目录不提供网络适配器。它使用 `Decimal`：

- 调用前按最坏完成 token 数估算，累计投影超费用上限或达到次数上限即**不发起下一次调用**；停止原因写入 `stopped_reason`，未运行请求写入 `unrun`。
- 未配置价格而设置费用上限时，直接以 `cost_unavailable` 停止、零调用；已配置价格但响应缺少用量时，本次标记 `cost_status=unavailable` 并停止后续调用。`tests/fixtures/sample_budget.json` 是固定预算停止样例，实际探测（异常超预算）与缺价格/缺用量也有单元测试。

### 人工封存（仅人工复核者执行）

```bash
python -m rag_eval seal-annotation data E10-Q001 \
  --reviewer HUMAN-REVIEWER \
  --verified-at 2026-12-28T10:00:00+08:00
```

该命令写入当前内容哈希；智能体不得代替人工执行，也不得为凑齐 `--require-verified` 批量封存草稿。

## 当前限制与 E11 交接

- 资料与题目只完成作者自编与自动结构/引文/泄漏校验，**人工内容核验未完成**；当前 `validate` 只能证明候选集结构合规，不能证明题目已正式标注。
- 候选内容仍有已知覆盖缺口，需在人工核验前处理或在验收记录中明确保留：`applied_table_code` 10 题目前是实验/规则应用情境题，24 份虚构资料尚无真正的 Markdown 表格或代码块样例；`alternatives` 等价出处仅由合成测试覆盖，候选 120 题未使用。候选集现含 8 道教师身份题与 12 道指定资料范围题。
- 跨划分防泄漏的题面/答案近重复检查基于规范化字符二元组 Jaccard，是词面启发式而非语义判定；同事实不同措辞仍依赖作者共享 `series_id`/`fact_key`，需在人工核验时继续复核。
- 评审工具用固定合成 TEST 数据验证了评分公式、无数据、失败分流、等价证据去重、预算停止与冻结门槛，并用临时已核验副本覆盖 `score`/`freeze`/`review-packet`/`review-ingest`/`compare` 的 CLI 正常路径与测试集 `--freeze` 门禁（缺快照、指纹不匹配、匹配快照）；**真实模型/Embedding 调用、真实调参对比（J01 实际记录与冻结）、测试集正式运行、人工评分（J02）和最终验收未运行**，且本任务未获得模型调用授权。
- E11 需先由人工核验并封存题集，再接入真实运行器导出 `score` 所需记录、运行（若获授权）真实实验、归档完整对比与评分证据，并按 `rag-acceptance.md` 的 J01–J02 补证；`paper/` 与真实私人数据不进入本目录。
