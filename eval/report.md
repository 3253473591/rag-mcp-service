# RAG Eval Report

- dataset: `eval/qa.jsonl` (sha256=1487e261b728debd22a876d31016f376efeb40932d8888d45d2d15b91a15af4c)
- git commit: `89c61290ab8f7ff74da5280b587f955dcf1c824b` (dirty=True)
- embedding: bge-m3 (1024d); topK=5; default asOf=2026-11-09; includeSuperseded=False
- chunk strategies: fixed, heading
- QA: 40 (35 answerable + 5 unanswerable)
- generated: 2026-12-08 17:37:43

## Answerable metrics

| chunkStrategy | answered | hit@1 | hit@3 | hit@5 | MRR | p50 | p95 | errors |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| fixed | 35 | 0.6857 | 0.7429 | 0.7429 | 0.7143 | 1504 | 3522 | 0 |
| heading | 35 | 0.8286 | 0.9429 | 0.9714 | 0.8819 | 20 | 52 | 0 |

Unanswerable (reported separately, not mixed into hit@k):

| chunkStrategy | falsePositiveRate | noAnswerAccuracy | abstained (NO_MATCH / TOO_NOISY) | answerableAbstained | errors |
|---|---:|---:|---|---:|---:|
| fixed | 0.2 | 0.8 | 3 / 1 | 0 | 0 |
| heading | 0.2 | 0.8 | 3 / 1 | 0 | 0 |

Thresholds from docs/05-non-functional.md: hit@5 >= 0.85, MRR >= 0.65 (heading/default;
fixed is reported as measured). Errors are counted separately and excluded from the
hit@k/MRR denominator. Gold was not changed to tune these numbers.

p50/p95 are the app-reported server-side retrieval time (`tookMs`, includes query
embedding + SQL + RRF). Client wall-clock p50/p95 (including PowerShell/HTTP) is in
`report.json` as `clientP50Ms`/`clientP95Ms`.

Gate: this script exits 1 on any retrieval error, and exits 2 when any answerable
question was abstained (`answerableAbstained > 0`). False abstention is a regression;
see docs/acceptance/phase7-abstain.md before changing `app.search.abstain.*`.

## Per-question detail

| strategy | id | answerable | rank | results | abstained | reason | topScore | server(ms) | client(ms) | error | asOf | top citation |
|---|---|---|---:|---:|---|---|---:|---:|---:|---|---|---|
| fixed | Q01 | True | 1 | 3 | False |  | 0 | 1509 | 1513.52 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| fixed | Q02 | True | 1 | 2 | False |  | 0 | 1503 | 1507.15 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| fixed | Q03 | True | 1 | 2 | False |  | 0 | 1508 | 1511.36 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| fixed | Q04 | True | 1 | 5 | False |  | 0 | 1508 | 1511.61 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.2  诊断流程 > 第4页 |
| fixed | Q05 | True | 0 | 3 | False |  | 0 | 1504 | 1508.1 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.3  血压分类 > 第4页 |
| fixed | Q06 | True | 1 | 4 | False |  | 0 | 3518 | 3522.44 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.3  血压分类 > 第4页 |
| fixed | Q07 | True | 0 | 3 | False |  | 0 | 3529 | 3532.64 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.3  初诊评估 > 第5页 |
| fixed | Q08 | True | 0 | 5 | False |  | 0 | 3522 | 3525.77 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.1  治疗原则 > 第5页 |
| fixed | Q09 | True | 1 | 5 | False |  | 0 | 3147 | 3151.02 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.3  生活方式干预 > 第5页 |
| fixed | Q10 | True | 1 | 1 | False |  | 0 | 1500 | 1504.35 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.1  启动药物治疗时机 > 第6页 |
| fixed | Q11 | True | 1 | 3 | False |  | 0 | 1517 | 1521.47 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.2  降压药物选择 > 第6页 |
| fixed | Q12 | True | 2 | 5 | False |  | 0 | 1518 | 1522.07 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.3  药物治疗方案 > 第8页 |
| fixed | Q13 | True | 1 | 5 | False |  | 0 | 1506 | 1510.03 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.6  血压≥ 180/110 mmHg 的紧急处理 > 5.4.6.1  血压≥ 180/110 mmHg，不伴心、脑、肾急 > 第9页 |
| fixed | Q14 | True | 0 | 1 | False |  | 0 | 1504 | 1507.97 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 7  转诊 > 第13页 |
| fixed | Q15 | True | 2 | 2 | False |  | 0 | 1890 | 1893.6 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.3  初诊评估 > 第4页 |
| fixed | Q16 | True | 1 | 1 | False |  | 0 | 1511 | 1513.78 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 9  筛查与预防 > 9.1  筛查方式 > 第13页 |
| fixed | Q17 | True | 0 | 3 | False |  | 0 | 1508 | 1511.18 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 1  基层高血压管理基本要求 > 1.1  组建管理团队 > 第2页 |
| fixed | Q18 | True | 0 | 2 | False |  | 0 | 1504 | 1508.33 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十三条 企业识别外部风险，应当关注下列因素： > 第4页 |
| fixed | Q19 | True | 1 | 2 | False |  | 0 | 1513 | 1516.9 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第四条 企业建立与实施内部控制，应当遵循下列原则： > 第2页 |
| fixed | Q20 | True | 1 | 4 | False |  | 0 | 3524 | 3528.45 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第四条 企业建立与实施内部控制，应当遵循下列原则： > 第2页 |
| fixed | Q21 | True | 1 | 1 | False |  | 0 | 1564 | 1567.35 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第二章 内部环境 > 第十八条 企业应当加强文化建设，培育积极向上的价值观和社会责任感，倡导诚实守信、爱岗敬业、 > 第4页 |
| fixed | Q22 | True | 1 | 5 | False |  | 0 | 1518 | 1522.25 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十三条 企业识别外部风险，应当关注下列因素： > 第4页 |
| fixed | Q23 | True | 1 | 5 | False |  | 0 | 1523 | 1525.87 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十三条 企业识别外部风险，应当关注下列因素： > 第4页 |
| fixed | Q24 | True | 0 | 5 | False |  | 0.718464585773888 | 1265 | 1268.9 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第四条 企业建立与实施内部控制，应当遵循下列原则： > 第2页 |
| fixed | Q25 | True | 1 | 5 | False |  | 0.667871077568293 | 39 | 55.81 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第四章 控制活动 > 第三十条 授权审批控制要求企业根据常规授权和特别授权的规定，明确各岗位办理业务和事项的权限 > 第5页 |
| fixed | Q26 | True | 1 | 5 | False |  | 0.641422344875326 | 895 | 898.28 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第四章 控制活动 > 第三十一条 会计系统控制要求企业严格执行国家统一的会计准则制度，加强会计基础工作，明确会计 > 第6页 |
| fixed | Q27 | True | 1 | 5 | False |  | 0.709431402188896 | 27 | 31.2 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第六章 内部监督 > 第四十四条 企业应当根据本规范及其配套办法，制定内部控制监督制度，明确内部审计机构（或经授 > 第7页 |
| fixed | Q28 | True | 1 | 5 | False |  | 0.631467743937064 | 58 | 60.88 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第六章 内部监督 > 第四十四条 企业应当根据本规范及其配套办法，制定内部控制监督制度，明确内部审计机构（或经授 > 第7页 |
| fixed | Q29 | True | 1 | 4 | False |  | 0.732985738996112 | 43 | 46.47 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| fixed | Q30 | True | 1 | 4 | False |  | 0.706520409688903 | 43 | 45.63 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| fixed | Q31 | True | 1 | 4 | False |  | 0.690834472427291 | 39 | 42.92 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| fixed | Q32 | True | 1 | 4 | False |  | 0.700512528419574 | 27 | 30.39 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| fixed | Q33 | True | 0 | 4 | False |  | 0.591565326897942 | 43 | 46.84 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| fixed | Q34 | True | 0 | 4 | False |  | 0.55643003506306 | 48 | 50.8 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| fixed | Q35 | True | 1 | 4 | False |  | 0.666825791233265 | 38 | 42.48 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| fixed | N01 | False | 0 | 0 | True | NO_MATCH | 0.468696828925232 | 59 | 73.85 | False | 2026-11-09 |  |
| fixed | N02 | False | 0 | 0 | True | NO_MATCH | 0.413156772444062 | 46 | 49.93 | False | 2026-11-09 |  |
| fixed | N03 | False | 0 | 0 | True | TOO_NOISY | 0.59690370301324 | 49 | 53.58 | False | 2026-11-09 |  |
| fixed | N04 | False | 0 | 0 | True | NO_MATCH | 0.512079356660934 | 40 | 42.69 | False | 2026-11-09 |  |
| fixed | N05 | False | 0 | 5 | False |  | 0.650122498016049 | 48 | 53.37 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.1  启动药物治疗时机 > 第6页 |
| heading | Q01 | True | 1 | 5 | False |  | 0.780201042408342 | 23 | 26.52 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| heading | Q02 | True | 1 | 5 | False |  | 0.756092704651098 | 20 | 23.23 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| heading | Q03 | True | 1 | 5 | False |  | 0.711968689673606 | 21 | 24.22 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.1  诊断标准 > 第4页 |
| heading | Q04 | True | 1 | 5 | False |  | 0.738136466023507 | 20 | 22.55 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.2  诊断流程 > 第4页 |
| heading | Q05 | True | 0 | 5 | False |  | 0.650995698156028 | 4 | 7.81 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.7  特殊情况的处理 > 第9页 |
| heading | Q06 | True | 1 | 5 | False |  | 0.758868603841281 | 20 | 23.54 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.2  高血压诊断标准 > 4.2.3  血压分类 > 第4页 |
| heading | Q07 | True | 1 | 5 | False |  | 0.709747395145273 | 54 | 56.49 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.1  治疗原则 > 第5页 |
| heading | Q08 | True | 1 | 5 | False |  | 0.757544707184923 | 56 | 59.49 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.2  降压目标 > 第5页 |
| heading | Q09 | True | 1 | 5 | False |  | 0.752233819105464 | 38 | 41.57 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.3  生活方式干预 > 第5页 |
| heading | Q10 | True | 1 | 5 | False |  | 0.751838654498942 | 19 | 22.57 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.1  启动药物治疗时机 > 第6页 |
| heading | Q11 | True | 3 | 5 | False |  | 0.761554596053464 | 21 | 24.15 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 1  基层高血压管理基本要求 > 1.3  保障基本药物 > 第2页 |
| heading | Q12 | True | 1 | 5 | False |  | 0.727685337889142 | 21 | 24.51 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.3  药物治疗方案 > 5.4.3.1  <80 岁、无合并症的高血压药物治疗方案 > 第8页 |
| heading | Q13 | True | 2 | 5 | False |  | 0.700242537245809 | 20 | 23.06 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 7  转诊 > 第13页 |
| heading | Q14 | True | 1 | 5 | False |  | 0.769757224931917 | 21 | 23.69 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 8  高血压长期随访管理 > 8.1  随访频率 > 第13页 |
| heading | Q15 | True | 2 | 5 | False |  | 0.69777532233153 | 24 | 27 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 4  高血压诊断与评估 > 4.3  初诊评估 > 第4页 |
| heading | Q16 | True | 1 | 5 | False |  | 0.746832221368821 | 23 | 27.1 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 9  筛查与预防 > 9.1  筛查方式 > 第13页 |
| heading | Q17 | True | 1 | 5 | False |  | 0.694639159527045 | 4 | 7.95 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 10  健康教育 > 10.1  基本要求 > 第13页 |
| heading | Q18 | True | 1 | 5 | False |  | 0.765788732625649 | 21 | 24.29 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第三条 本规范所称内部控制，是由企业董事会、监事会、经理层和全体员工实施的、旨在实现控制目 > 第2页 |
| heading | Q19 | True | 1 | 5 | False |  | 0.737203224526517 | 20 | 22.76 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第四条 企业建立与实施内部控制，应当遵循下列原则： > 第2页 |
| heading | Q20 | True | 1 | 5 | False |  | 0.732823240848201 | 21 | 23.78 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第四条 企业建立与实施内部控制，应当遵循下列原则： > 第2页 |
| heading | Q21 | True | 5 | 5 | False |  | 0.731384719463472 | 52 | 55.11 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十四条 企业应当采用定性与定量相结合的方法，按照风险发生的可能性及其影响程度等，对识别 > 第5页 |
| heading | Q22 | True | 1 | 5 | False |  | 0.669408240600514 | 20 | 23.16 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十二条 企业识别内部风险，应当关注下列因素： > 第4页 |
| heading | Q23 | True | 1 | 5 | False |  | 0.662648538149699 | 20 | 22.64 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第三章 风险评估 > 第二十二条 企业识别内部风险，应当关注下列因素： > 第4页 |
| heading | Q24 | True | 3 | 5 | False |  | 0.715458789496689 | 20 | 23.11 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第一章 总 则 > 第五条 企业建立与实施有效的内部控制，应当包括下列要素： > 第2页 |
| heading | Q25 | True | 1 | 5 | False |  | 0.63659827272913 | 7 | 21.09 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第四章 控制活动 > 第三十条 授权审批控制要求企业根据常规授权和特别授权的规定，明确各岗位办理业务和事项的权限 > 第6页 |
| heading | Q26 | True | 1 | 5 | False |  | 0.646680323674637 | 20 | 22.43 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第四章 控制活动 > 第三十三条 预算控制要求企业实施全面预算管理制度，明确各责任单位在预算管理中的职责权限，规 > 第6页 |
| heading | Q27 | True | 1 | 5 | False |  | 0.73388434057394 | 21 | 23.76 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第六章 内部监督 > 第四十四条 企业应当根据本规范及其配套办法，制定内部控制监督制度，明确内部审计机构（或经授 > 第7页 |
| heading | Q28 | True | 1 | 5 | False |  | 0.700634419918065 | 19 | 21.8 | False | 2026-11-09 | 《enterprise-policy-2026》v2026（2026-01-01 生效） > 第六章 内部监督 > 第四十五条 企业应当制定内部控制缺陷认定标准，对监督过程中发现的内部控制缺陷，应当分析缺陷 > 第8页 |
| heading | Q29 | True | 1 | 5 | False |  | 0.734389142132454 | 3 | 5.88 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| heading | Q30 | True | 1 | 5 | False |  | 0.698628081036202 | 3 | 6.91 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| heading | Q31 | True | 1 | 5 | False |  | 0.688471272356212 | 3 | 5.19 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.1 诊断标准 > 第1页 |
| heading | Q32 | True | 1 | 5 | False |  | 0.691383127817506 | 3 | 5.78 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| heading | Q33 | True | 1 | 5 | False |  | 0.634436299074809 | 4 | 7.1 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 5.2 降压目标 > 第2页 |
| heading | Q34 | True | 1 | 5 | False |  | 0.583574687455585 | 7 | 10.62 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 8.1 随访频率 > 第2页 |
| heading | Q35 | True | 1 | 5 | False |  | 0.567132233677135 | 6 | 9.99 | False | 2024-06-01 | 《hypertension-2024》v2024（2024-01-01 生效） > 测试用摘编 > 4.2 高血压诊断标准 > 4.2.2 诊断流程 > 第1页 |
| heading | N01 | False | 0 | 0 | True | NO_MATCH | 0.461005121262882 | 24 | 27.71 | False | 2026-11-09 |  |
| heading | N02 | False | 0 | 0 | True | NO_MATCH | 0.449926799544506 | 20 | 22.42 | False | 2026-11-09 |  |
| heading | N03 | False | 0 | 0 | True | TOO_NOISY | 0.609362374062201 | 20 | 22.84 | False | 2026-11-09 |  |
| heading | N04 | False | 0 | 0 | True | NO_MATCH | 0.4956940111932 | 20 | 22.59 | False | 2026-11-09 |  |
| heading | N05 | False | 0 | 5 | False |  | 0.674561165848281 | 22 | 24.74 | False | 2026-11-09 | 《hypertension-2025》v2025（2025-01-01 生效） > 5  高血压治疗 > 5.4  降压药物治疗 > 5.4.2  降压药物选择 > 第6页 |

Run command:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\eval.ps1
```
