# 市中心血站 · 每日发血分配服务（Java 17，零外部依赖）

各医院每天提交用血申请，本服务从在库血袋中挑出**具体哪几袋发给哪条申请**，
输出可审计的分配方案。实现完整覆盖题目中的全部难点：

- 红细胞与血浆的 **ABO 相容方向正好相反**（红细胞 O 是万能供者；血浆 AB 是万能供者）；
- **Rh 阴性血优先保障育龄女性与急诊**：优先级排序 + Rh- 库存保留闸门 + 育龄女性禁止 Rh+ 兜底；
- **辐照血袋保存期缩短**：辐照红细胞实际效期 = `min(原始效期, 辐照日 + 14 天)`；
- **血小板只能放 5 天**；
- **FEFO（近效期先用）与稀有血型保护的权衡**：加权评分 + 临期救援折扣 + 稀有度代价；
- **申请总量超过在库量时的优先级取舍**：急诊 → Rh- 育龄/妊娠女性 → 其他 Rh- → 到位时间 → 单号；
- 自带一小批样例：**35 袋血、14 条申请、5 家医院**，并附 **262 项断言**的自检；
- 另含零依赖 HTTP 服务（JDK 内置 `HttpServer` + JSON 输出），可直接启动后用 curl 调用。

## 快速开始

需要 JDK 17+（本机 Homebrew 的 `/opt/homebrew/opt/openjdk@17`、`openjdk@21` 已验证；
脚本会自动探测，也尊重 `JAVA_HOME`）。

```bash
# 编译 + 运行样例演示，打印完整中文分配方案
./run-demo.sh

# 编译 + 运行全部自检断言（262 项，退出码 0 表示通过）
./run-tests.sh

# 启动 HTTP 服务（默认 8080，可传端口；仅监听 127.0.0.1）
./run-server.sh 18080
#   curl http://127.0.0.1:18080/health
#   curl http://127.0.0.1:18080/api/allocation | python3 -m json.tool | head

# 或使用 Maven（pom.xml 无任何外部依赖）
JAVA_HOME=/path/to/jdk-17 mvn compile
mvn test            # 编译自检代码；断言入口是 SelfTest 的 main，用 ./run-tests.sh 运行
```

也可以直接指定分配基准日：`./run-demo.sh 2026-12-08`。
固定样例基准日为 `2026-12-07`，任何人任何时间运行结果一致（确定性算法 + 固定数据）。

最近一次完整运行输出已保存在 [`docs/sample-output.txt`](docs/sample-output.txt)。

## 目录结构

```
src/main/java/com/bloodcenter/dispatch/
├── Main.java                         # CLI 入口：装配样例 → 分配 → 打印报告
├── model/                            # 领域模型（不可变 record/枚举）
│   ├── AboGroup.java                 #   ABO 双向相容规则（核心）
│   ├── RhFactor.java                 #   RhD 阴阳
│   ├── BloodType.java                #   血型 = ABO + Rh（如 A-、O+）
│   ├── ComponentType.java            #   红细胞/血浆/血小板 + 默认保存期
│   ├── Sex.java / PatientProfile.java#   患者画像 + 育龄女性识别
│   ├── BloodBag.java                #   在库血袋（含辐照标记与工厂）
│   └── BloodRequest.java             #   医院用血申请
├── compat/
│   ├── MatchLevel.java               # 匹配级别（同型/ABO替代/Rh替代/紧急兜底/不相容）
│   └── CompatibilityEngine.java      # 纯函数相容判定（方向相反的规则在这里落地）
├── policy/
│   └── AllocationPolicy.java         # 全部策略参数、评分权重、稀有度表、辐照效期
├── service/
│   ├── AllocationResult.java         # 结果/明细/履行情况/临期预警类型
│   └── BloodAllocationService.java   # 分配服务主流程（排序→过滤→评分→贪心→诊断）
├── report/
│   └── ReportRenderer.java           # 中文终端报告（CJK 宽度对齐表格）
├── web/
│   ├── AllocationHttpServer.java     # 零依赖 HTTP 适配（/health、/api/allocation）
│   └── JsonAllocationWriter.java     # 分配结果 JSON 序列化
└── sample/
    └── SampleData.java               # 35 袋血 + 14 条申请的自造样例
src/test/java/com/bloodcenter/dispatch/
└── SelfTest.java                     # 零依赖断言自检（规则不变量 + 样例剧情 + JSON）
scripts/java-env.sh                  # JDK 探测（被脚本 source）
build.sh / run-demo.sh / run-tests.sh / run-server.sh
pom.xml
```

## 领域规则口径

### 1. ABO 相容：红细胞与血浆方向相反

判定问的是“**供者的什么东西会攻击受者**”：

- **红细胞 / 血小板（细胞成分）**：看供者红细胞表面的 A/B 抗原，不能被受者血浆中的抗体攻击。

  | 供者 ＼ 受者 | O | A | B | AB |
  |---|---|---|---|---|
  | **O**（无 A/B 抗原，红细胞万能供者） | ✅ | ✅ | ✅ | ✅ |
  | **A**（带 A 抗原） | ❌ | ✅ | ❌ | ✅ |
  | **B**（带 B 抗原） | ❌ | ❌ | ✅ | ✅ |
  | **AB**（带 A+B 抗原） | ❌ | ❌ | ❌ | ✅ |

- **血浆（抗体成分）**：看供者血浆里的抗-A/抗-B，不能攻击受者红细胞的 A/B 抗原。
  方向与上表**正好反转**：

  | 供者血浆 ＼ 受者 | O（红细胞无抗原） | A（有 A） | B（有 B） | AB（有 A+B） |
  |---|---|---|---|---|
  | **AB**（无抗体，血浆万能供者） | ✅ | ✅ | ✅ | ✅ |
  | **A**（含抗-B） | ✅ | ✅ | ❌ | ❌ |
  | **B**（含抗-A） | ✅ | ❌ | ✅ | ❌ |
  | **O**（含抗-A+抗-B） | ✅（仅 O 受者） | ❌ | ❌ | ❌ |

  > 易错点：`O 型血浆` 只能发给 `O 型患者`；而 `O 型患者` 的红细胞没有 A/B 抗原，
  > 反而**可以接受任意 ABO 型血浆**。样例 REQ-06（O 型急诊血浆）与 REQ-07/REQ-14
  > 专门覆盖这一反差。血小板按细胞成分采用红细胞方向规则（本模型的简化口径，
  > 实际临床还需评估制品中残留血浆的抗体与容量，已在 `ComponentType` 注释中说明）。

### 2. RhD 策略

- 血型技术相容：`Rh- 袋 → Rh+ 受者` 方向安全（供者细胞无 D 抗原），但消耗稀有资源，
  评分为 `RH_SUBSTITUTION / ABO_AND_RH_SUBSTITUTION` 加稀有度代价；
  `Rh+ 袋 → Rh- 受者` 通常禁忌。
- **重点保护人群**：`PatientProfile.rhProtectedFemale()` = Rh 阴性且
  （妊娠/产后 或 15–49 岁女性）。对该人群**任何情况（含急诊）都不允许 Rh+ 兜底**，
  防止 RhD 致敏影响后续妊娠。
- **急诊 Rh- 患者**在 Rh- 库存耗尽时，允许 `RH_EMERGENCY_FALLBACK` 高代价兜底，
  分配标签强制告警（提示评估 RhIG/知情）。
- **Rh- 库存保留闸门**：Rh- 袋不发给**非急诊**的 Rh+ 申请——Rh 阴性血优先留给
  Rh- 患者、育龄女性和急诊。

### 3. 效期与 FEFO

- 普通红细胞 35 天、血小板 5 天（自采血日）；冰冻血浆 365 天。
- 辐照红细胞效期缩短为**辐照日 + 14 天**，与原始效期取较早者；
  辐照血小板仍受 5 天上限。已过有效失效日的袋子一律不发。
- 评分中的效期项按 `剩余天数 / 30` 封顶归一（避免血浆一年效期压过血型匹配），
  同匹配档、同稀有度下严格 FEFO。
- **临期救援折扣**：剩余 ≤ 4 天的袋子按紧迫度给最高 10 分的成本折扣，
  使“明天就过期”的袋子可以跨匹配档被优先用掉（例如样例中剩 1 天的 O- 袋
  发给 A- 产后出血患者、当天到期的 A+ 血小板发给化疗患者）。

### 4. 辐照硬需求

`irradiatedRequired=true` 的申请（移植、免疫缺陷、新生儿等 TA-GVHD 高风险）
**只能用辐照袋**；辐照袋用于非辐照申请时加 12 分错配惩罚
（高于一个匹配档的 10 分），保护专用库存，只有临期救援或普通相容袋耗尽时才被跨用。

## 分配算法（`BloodAllocationService`）

每批数据执行：

1. **排序申请**（`TRIAGE_ORDER`，确定性）：
   急诊 → Rh- 育龄/妊娠女性 → 其他 Rh- 患者 → `requiredBy` → `submittedOn` → 申请号。
2. **逐条申请枚举在库袋**，硬过滤：成分一致 → 血型相容（含 Rh 兜底策略）→
   未过期 → 辐照硬需求 → Rh- 保留闸门。
3. **候选评分**（`AllocationPolicy`，越低越优先）：

   ```
   cost = 10 × 匹配级别序值
        + 5  × 稀有度(0..1)            // Rh- 血型 0.85~1.0，AB 血浆 0.85，常见 O+ 0.05
        + 3  × clamp(剩余天数/30, 0,1) // FEFO
        + 12 × 辐照错配(仅辐照袋给非辐照需求)
        − 10 × 临期救援因子(剩余≤4天时线性, 当天到期=1)
   ```

   同分按血袋号排序，保证可复现。
4. **贪心取袋**至申请数量；已发袋从在库快照移除（一袋最多发一次）。
5. **诊断与预警**：未满足申请给出缺口构成原因；分配后剩余且 ≤5 天到期的袋子
   进入报废风险预警。

这是**优先级驱动的可解释贪心**，也是血站日常发血的主流形态：每条分配都带
评分分解和规则标签（`docs/sample-output.txt` 第二节可见）。
权重全部集中在 `AllocationPolicy.defaults()`，可按本血站口径调整
（例如救援窗口改 3 天、调整稀有度表）。

## 样例数据与结果解读

数据由 `SampleData` 固定构造，基准日 **2026-12-07**：

- 库存 35 袋：红细胞 20（O/A/B/AB 各 Rh±，含 6 袋 Rh-、4 袋辐照）、
  血浆 7（AB/A/B/O）、血小板 8（A/O/B/AB，含 1 袋辐照）。
- 申请 14 条共 **38 袋**，来自 5 家医院；红细胞需求 26 > 红细胞库存 20。

本次策略下结果：**发出 31 袋，缺口 7 袋**；血浆 7/7、血小板 5/5 全满足，
红细胞 19/26（73%）。关键剧情：

| 申请 | 场景 | 结果 | 体现的规则 |
|---|---|---|---|
| REQ-02 市妇幼 A- 29岁产后大出血（急诊+育龄） | 需 4 袋红细胞 | **4/4**：A-N-01/02 同型 + O-N-01（剩3天临期）/O-N-02 相容 | Rh- 优先保障育龄急诊；临期稀有 O- 恰好救急；FEFO |
| REQ-09 市妇幼 B- 34岁妇科择期 | 需 2 袋 | **1/2 部分**：仅 B-N-01；可替代 O- 已被更高优先级 REQ-02 调用 | 总量不足时的优先级权衡；Rh- 育龄女性禁 Rh+ |
| REQ-01 市一 A+ 车祸创伤（急诊，6 袋） | 大用量 | **6/6**：3 袋 A+ 同型按效期取 + 临期辐照 A-IR-01 救援 + O+ 相容 2 袋 | 急诊最高优先；FEFO；辐照袋临期跨用有惩罚与标签 |
| REQ-03 肿瘤医院 A+ 移植（需辐照，2 袋） | 辐照硬需求 | **2/2**：A-P-IR-02 同型 + O-P-IR-01（明天到期）相容 | 辐照专用库存保护；缩短效期的临期辐照袋用于适应症患者 |
| REQ-04 肿瘤 A+ 化疗血小板 3 袋 | 5 天效期 | **3/3**：PLT-A-P-01（当天到期）、P-02（剩2天）、P-03（剩4天） | 血小板 FEFO |
| REQ-12 市一 O+ 颅脑损伤（急诊血小板 1） | 紧急 | **1/1**：PLT-O-P-01（剩1天） | 急诊 + 临期优先 |
| REQ-06 中心 ICU O 型急诊血浆 3 袋 | 反向相容 | **3/3**：2 袋 O 同型 + 1 袋 A 血浆（O 受者可接受任意血浆） | 血浆方向与红细胞相反；稀有 AB 血浆被稀有度分保护 |
| REQ-14 中医 B 型急诊血浆 2 袋 | 反向相容 | **2/2**：B 同型 + AB 万能血浆 1 袋 | B 受者只能用 B/AB 血浆；O 血浆对 B 不相容被拒 |
| REQ-07 一院 A 型血浆 2 袋 | 反向相容 | **2/2**：A 同型 + 剩余 AB 血浆 | O 血浆不能给 A（引擎硬拒，自检覆盖） |
| REQ-05 中心 O+ 心外科 4 袋 / REQ-11 中心 O+ 骨科 3 袋 | 常规大量需求 | REQ-05 **1/4**（最后 1 袋 O+ 为辐照袋跨用）、REQ-11 **0/3** | 红细胞总量缺口经急诊/高优先申请分配后的取舍；报告给出诊断 |
| 剩余预警 | 3 袋血小板（B+ 剩2天、O+ 剩3天、AB+ 剩4天）无对应需求 | 报废风险提示 | FEFO 救援后仍无出库渠道的临期库存 |

## 自检覆盖（`SelfTest`，262 项断言）

`./run-tests.sh` 运行，主要测试组：

1. ABO 双向相容表逐格核对（红细胞 16 格 + 血浆 16 格的正反例）；
2. 匹配级别、Rh 兜底、育龄女性禁令、血浆/成分错配；
3. 辐照红细胞 `辐照日+14天` 缩效期、辐照血小板 5 天上限；
4. 血小板 5 天保存期；
5. FEFO：同型两袋不同效期，单选/多选都先取临期；
6. 短缺时唯一血袋给急诊（乱序输入验证排序而非输入顺序）；
7. Rh- 保留闸门：非急诊 Rh+ 不可动用 Rh-，急诊可以且打标签；
8. Rh- 育龄女性即使急诊也不接受 Rh+；急诊 Rh- 男性获告警兜底；
9. 血浆反向规则端到端（O 血浆→A 被拒、A 血浆→O 可发）；
10. 样例端到端不变量：袋号不重复、全部相容/未过期/辐照合规、数量勾稽、
    两次运行序列完全一致、处理顺序等于比较器；
11. 样例关键剧情断言（REQ-02/09/03/13/04/12/11/06/14 的具体袋号与状态）；
12. 报告渲染含全部章节；
13. JSON 序列化：字段、括号配平、全部袋号出现、字符串转义。

## HTTP 接口（可选的服务化形态）

`./run-server.sh [port]` 启动 JDK 内置 HTTP 服务（已用 curl 冒烟验证）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/health` | 健康检查 `{"status":"UP",...}` |
| GET | `/api/allocation` | 对内置样例批次执行分配，返回完整方案 JSON（14 条履行、31 条分配、3 条临期预警） |
| GET | `/` | 接口说明 |
| 其他 | `/api/allocation` | 405 JSON 错误 |

JSON 结构与 `AllocationResult` 对应：`fulfillments[]`（含患者画像、状态、诊断）、
`assignments[]`（含血袋、匹配级别、评分分解、规则标签）、`surplusBags[]`。
生产接入时把 `AllocationHttpServer` 中的 `SampleData.build()` 替换为
从数据库/医院接口加载的批次，并为 POST 增加请求反序列化即可；
在 Spring Boot 中则直接把 `BloodAllocationService` 声明为 `@Service` 注入。

## 作为服务接入

核心是无框架依赖的 `BloodAllocationService`，可直接被任意 Java 服务调用：

```java
AllocationPolicy policy = AllocationPolicy.defaults();   // 或自定义权重/窗口
BloodAllocationService service = new BloodAllocationService(policy);

// inventory / requests 可由数据库/医院接口映射为 record：
//   BloodBag(bagId, component, BloodType.parse("A+"), collectedOn, expiresOn,
//            irradiated, irradiatedOn)
//   BloodRequest(requestId, hospital, department, component, qty,
//            new PatientProfile(BloodType.parse("A-"), Sex.FEMALE, 29, true),
//            emergency, irradiatedRequired, submittedOn, requiredBy, note)
AllocationResult result = service.allocate(LocalDate.now(), inventory, requests);

for (Assignment a : result.assignments()) {
    // a.bag().bagId() -> a.requestId()：发血指令；a.cost()/a.tags()：审计依据
    issueDispatch(a);
}
for (Fulfillment f : result.fulfillments()) {
    if (f.unmet() > 0) escalate(f.request(), f.diagnosis()); // 跨院调剂/招募/上报
}
```

接入 Spring Boot 时只需把它声明为 `@Service`，在定时任务（每日早批）或
`POST /api/allocate` 中调用；持久化可用 MyBatis/JPA 映射 `blood_bag`、
`blood_request` 表，报告可落库为 `allocation_batch / assignment`。
本项目已自带一个零依赖的 `com.sun.net.httpserver.HttpServer` 适配器
（`web/AllocationHttpServer` + `web/JsonAllocationWriter`，`./run-server.sh` 启动），
可作为不引入 Web 框架时的直接部署形态，也可作为 Spring 接入前的联调参考。

## 设计取舍与可扩展点

- **贪心优先级 vs 全局最优**：当前方案按临床优先级顺序做可解释贪心，符合血站
  人工发血的决策习惯且每条决策可审计；若要做跨申请的全局最优（如最小化总报废 +
  最大化满足率的约束规划），可在 `BloodAllocationService` 之外加一层
  打分/求解器，候选评分 `CostBreakdown` 已提供现成的边权。
- **稀有度表/权重为演示口径**：生产应按本地人群血型频率、近 30 天库存水位、
  医院 SLA 标定；`AllocationPolicy` 是不可变 record，可从配置中心加载。
- **数量模型**：约定 1 袋 = 1 单位；真实血袋有容量（如红细胞 1.5U/2U）、
  交叉配血、备血/实际用血区分，可在 `BloodBag`/`BloodRequest` 上扩展。
- **血小板 ABO 简化**：见 `ComponentType` 注释；如需严格口径可在
  `CompatibilityEngine` 中为血小板单独实现“细胞抗原 + 残留血浆抗体”双维判定。
- **未覆盖的真实流程**：交叉配血（主侧/次侧）、血液制品放行状态、冷链记录、
  发血后回执与退血、跨院调拨审批；领域引擎的规则层与这些流程正交，可逐步挂载。
