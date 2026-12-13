# M2 统一 PDF 接入：从原件到可追溯的图文与表格

> 文档版本：0.11；状态：实施记录与教程草案（真实依赖验收及逐文件复现步骤待完成）；PDF配置、持久worker、候选及派生件接收、逐页校对与不可变发布已有代码；更新：2026-12-06。
> 维护角色：项目维护者；适用范围：路线图 S2 的 PDF 接入，不包含独立图片上传的完整实施。

本切片接在“集合上传不可变原件”之后，为阅读、校对及 S3 索引提供正式解析修订。首版只接收 PDF，不包含独立图片上传；目标覆盖普通、扫描、页间混合、同页混合 PDF，保留文字、图片和表格出处。学习者可按页核对原 PDF 与解析结果，并可修改、确认或跳过；首版不要求区域高亮。页面呈现细则见[前端开发规范](../frontend-design-direction.md)。完整结果未取回或校验失败时，整份 PDF 重新发起新 attempt，不做页级 OCR 缓存或跨 attempt 拼接。视觉模型解图和跨页表格智能拼接暂缓。

**阅读须知：功能代码主链已接入，但尚未完成真实环境验收，不能据此认定生产可用。** 已实现管理员可视化配置/密钥加密/动态限制、Java持久任务派发、Python worker与MinerU batch检查点、v2候选回传、Java校验、私有OSS派生图存储、逐页原文校对、不可变修订发布和索引请求登记；配置页可在API密钥等条件满足后启用 PDF。当前缺口是 MySQL V13/V14真实迁移、真实OSS及浏览器联调、真实PDF业务请求和复杂扫描质量验收。顺序仍以[项目路线图](../development-roadmap.md)为准。

> 历史证据说明：`evidence/pdf-research-2026-12-04/` 保留调研当天0.3.84基线及原始摘要。其离线脚本的版本冲突断言针对旧依赖，不能作为升级后回归命令；SDK/Loader结构输出的源码发现仍需结合真实API验收。当前升级验证见[LangChain迁移教程](M2_LangChain文档与检索迁移.md)。

## 1. 涉及角色与用例图

- 学习者：上传自己的 PDF，查看处理状态，对照原页校对，读取图片/表格，删除来源。
- 管理员：维护解析配置和生效状态；该权限不授予他人私人正文访问权。平台配置页面已实现。
- Python 文档处理服务：以服务身份执行受限任务，回传候选；它是系统协作者，不是可登录的人类角色。

以下边界内的代码已实现；图中的整链路仍需真实依赖验收。

```mermaid
flowchart LR
  learner[学习者]
  admin[管理员]
  worker[Python 文档处理服务]
  subgraph boundary[LearnWeave 统一 PDF 接入：代码已接入，真实集成验收待完成]
    upload([上传 PDF 并查看状态])
    parse([受限解析与保存逐页候选])
    review([对照原页校对或跳过])
    read([读取授权图文和表格])
    remove([撤权并异步清理])
    config([维护上传及解析配置])
  end
  learner --- upload
  learner --- review
  learner --- read
  learner --- remove
  worker --- parse
  admin --- config
```

## 2. 完整链路图

图中实现事实以代码调用链为准；公共API真实业务调用、MySQL迁移和浏览器/OSS验收待执行。

```mermaid
flowchart TD
  A[学习者选择 PDF] --> B[前端读取有效能力与限制]
  B --> C{已启用且满足限制？}
  C -- 否 --> D[显示不可用或超限原因]
  C -- 是 --> E[Java 校验身份与集合归属并冻结配置]
  E --> F[私有 OSS 直传]
  F --> G[Java 确认实际字节与原件摘要]
  G -- 核验失败 --> H[候选登记清理并释放预留]
  G -- 核验成功 --> I[同事务登记来源与持久处理任务]
  I --> J[Python 按任务授权取原件并核验摘要]
  J --> K[Python 调用 MinerU 公共 API 并核验逐页结果]
  K --> L{输出完整且质量可靠？}
  L -- 需核对 --> M[保存页候选与对照图并释放执行槽]
  M --> N[学习者校对或明确跳过]
  N --> O[Java 复核校对基线版本]
  L -- 是 --> P[图表派生件登记与受限上传]
  O --> P
  P --> Q[OSS 核验后标记 available]
  Q --> R[Java 复核来源权限与 epoch 及任务有效性]
  R -- 有效 --> S[事务发布不可变修订与图表引用]
  S --> T[授权阅读并显示物理页码]
  S --> U[自动请求 S3 索引]
  U --> V{索引是否就绪？}
  V -- 是 --> W[显示可检索]
  V -- 否 --> X[显示未就绪及原因]
  K -- 超时或中断 --> Y[保存失败范围并允许显式重试]
  Y --> J
  R -- 删除或取消或租约失效 --> Z[拒绝发布并登记候选清理]
  T --> AA[删除来源即时撤权]
  AA --> AB[持久任务清理原件及派生件与索引]
  AB -- 失败 --> AC[显示 blocked 并提供重试]
```

## 3. 功能目标、需求与当前基线

权威依据是[需求 R9](../requirements.md#requirement-r9)、[M2 模块边界](../modules.md)、[统一 PDF 设计](../design.md#s2-unified-pdf)、[图片表格设计](../design.md#pdf-images-tables)、[配置设计](../design.md#platform-configuration)和[工程规范](../project-conventions.md)。本文不重新定义额度或阶段门槛。

AC-R9-01 要求文本/扫描/混合 PDF 的解析与页码出处；AC-R9-02 要求学习者左右对照并确认/修订/跳过；AC-R9-03 要求完整文件任务可显式重试且提示可能再次计费；AC-R9-04 要求不可变解析修订和索引状态分离；AC-R9-05 要求超限与失败状态可观察。配置关联 AC-R10-01～04，归属、去重、原子性和删除还需回归 AC-R9-07～09、R18。

### 3.1 先读真实入口

以下路径均从仓库根目录起算，核对基线为 `91ed16bf1355692fd8aa429fa39cf37f5b7f147e` 加当前文档工作区；这不是未来实现提交号。

2026-12-13 清理说明：下表保留原核对基线；无业务调用的 `ai-service/app/pdf_text.py` 实验已删除，`requirements.txt` 与 `requirements.lock` 中的 pypdf 依赖已移除。当前 PDF 处理使用 MinerU 路径；后文使用 pypdf 检查样本的历史测量记录保持原样。

| 入口 | 当前事实 | 本切片要补的边界 |
| --- | --- | --- |
| `frontend/src/stores/uploadQueue.ts`、`frontend/src/api/sources.ts`、`frontend/src/components/CollectionSourcesPage.vue` | 已有上传队列、动态能力和外发授权确认 | 浏览器端到端验收；当前不要求bbox区域高亮 |
| `business-backend/src/main/java/com/example/learnweave/content/controller/SourceUploadController.java` | 准备、确认、状态、取消接口已存在 | 沿用接口，不另建 PDF 专用上传链 |
| 同目录 `SourceController.java` | 来源、原件、任务、正文和重试入口 | 扩展 PDF 修订读取；新增接口不能冒充现有 |
| `business-backend/src/main/java/com/example/learnweave/content/service/impl/SourceAcceptancePolicy.java` | 从配置修订读取文件上限；PDF准入检查开关与MinerU密钥 | 验证真实配置、迁移与上传链路 |
| `business-backend/src/main/java/com/example/learnweave/content/storage/SourceProcessingClient.java` | 文本走 v1；PDF由 `acceptPdf` 发 v2任务受理身份 | Python候选与Java正式发布的业务集成验收 |
| `business-backend/src/main/java/com/example/learnweave/content/dto/SourceProcessingResult.java` | 有 PageLocator 类型，但没有图表结果模型 | 有类型的 v2 负载；类型存在不等于业务支持 |
| `ai-service/app/source_processing.py` | 严格文本 Loader，命令只接受两种文本媒体类型 | 增加 PDF 处理器路由与配置快照 |
| `ai-service/app/main.py` | 提供PDF任务受理及候选读取；worker持久轮询 | worker中断恢复、远端超时及真实数据库验收 |
| `ai-service/app/pdf_text.py` | pypdf 提取实验，50 MiB/200 页等硬编码；无 OCR，未找到业务调用 | 不作为统一解析器；迁移时处理掉被替代路径 |
| `ai-service/requirements.txt` | pypdf 6.9.2、langchain-core 1.9.0、text-splitters 1.2.0、langsmith SDK 0.16.8；无 MinerU | 先验证依赖，再更新输入清单及锁文件 |

直觉误区：任一组件有代码或构建通过就代表PDF端到端可用。实际原因：功能实现与MySQL/OSS/浏览器/供应商业务验收是不同证据层级。

## 4. 演进与裁剪

这里的场景来自明确验收风险，**没有已发生的 PDF 事故或吞吐量测量记录**。

| 档位 | 解决的问题与触发依据 | 新增成本及裁剪 |
| --- | --- | --- |
| 玩具版 | 本地提取可选中文本，帮助认识 PDF；现有实验接近这一档 | 没有 OCR/图表/恢复，不能交付 R9 |
| 最小可用 | 学习者上传 PDF，能对照原页读图文并确认/修订；AC-R9-01、02、05 | 单 worker、公共API适配、配置快照、完整解析候选、图表及授权读取；不做视觉描述和自动跨页拼接 |
| 能扛故障 | 处理中断、响应丢失和删除后迟到输出；AC-R9-03、09、R18 | 持久 batch/attempt 对账、整文件显式重试、幂等登记、租约门禁和清理；不得发布不完整ZIP内容 |
| 能并发 | 确有多 worker 需求或并发验收失败 | 扩容前验证统一锁序、领取冲突与资源槽；首版不为假设规模增分布式锁 |
| 生产级 | 第二设备试用、运行指标及恢复门槛进入交付 | TLS、监控、容量实测、备份恢复和删除重放，沿 S9 闭合 |

**当前停点是代码主链已接入、真实集成验收未完成。** `mineru_client.py` 在创建batch后、上传前持久保存检查点；`pdf_execution.py` 与Alembic 0005保存attempt与供应商提交阶段；worker在既有batch状态下继续查询，不重复申请/上传。Java接收PDF候选和图片，人工校对后生成不可变修订并触发索引请求。仍须验证任务服务重启恢复、超时政策、数据库迁移、OSS权限/清理、浏览器交互与真实PDF业务质量；PDF启用不等于这些验收已通过。

| 机制 | 真实引入理由 | 无该场景时的最小版本 | 责任分类 |
| --- | --- | --- | --- |
| 耗时执行移出事务 | OCR 可能长时间占用，数据库锁不能包住远程解析等待 | 本地离线脚本无业务事务 | 通用税，首次接业务时引入 |
| 幂等与最终字节摘要 | 上传/完成响应可能丢失；不能产生重复正式修订 | 单次离线输出可只留文件 | 通用税，持久交互时引入 |
| 生命周期清理 | 私有 OSS 派生图不能遗留无主副本 | 本机临时目录退出清除 | 通用税，首次持久化派生图时引入 |
| 用户派生额度 | 图片体积不包含在原件空间中，需求明确限制资源 | 单用户实验可用进程磁盘限额 | 本场景业务税，不泛化成任意配额系统 |
| 整文件失败恢复与人工校对 | 结果不完整时整文件新 attempt；用户核对原页和解析结果 | 离线故障注入模拟完整/损坏/缺失 ZIP；校对UI以合成PDF进行浏览器联调 | 整文件重试和人工校对属于 S2；页级 OCR 缓存不是目标 |
| 撤权 epoch | 来源删除后旧任务不能再次发布 | 无私有来源的离线工具无需授权代次 | 本平台授权责任，沿用现有机制 |

## 5. 方案查证与版本锁定

### 5.1 官方公共 API 查证

用户已确认采用 MinerU 公共 API，不部署本地解析引擎和模型。2026-12-04 通过 Context7 查阅[官方公共 API 文档](https://mineru.net/apiManage/docs)，确认申请上传地址、上传后自动解析、轮询批次和结果 ZIP 链路。2026-12-05已用一份23页可搜索文字PDF跑通真实请求与ZIP取回。Token有效并证明该账号的本次v4链路可用；未验证纯扫描、混合页、不同模型选项、远端保留/删除或请求故障恢复。

| 外部接口 | 调用方/鉴权 | 核心输入 | 核心输出 | 状态与含义 |
| --- | --- | --- | --- | --- |
| `POST https://mineru.net/api/v4/file-urls/batch` | Python；服务端 Bearer Token | `files:array` 必填；每项 `name:string`、`data_id:string`；`model_version:string` 按官方当前能力选择 | `code:int`、`data.batch_id:string`、`data.file_urls:array` | HTTP成功仍需 `code=0`；认证/配额/参数/服务故障按供应商响应分类，未知业务码保留脱敏类别 |
| `PUT` 到返回的上传地址 | Python；只使用地址限定授权，不转发 API Token | 原件字节，绑定平台已核验摘要和大小 | 上传确认，随后由供应商自动解析 | 按地址协议核验成功；超时不等于未上传，先查任务而非重复提交 |
| `GET https://mineru.net/api/v4/extract-results/batch/{batch_id}` | Python；服务端 Bearer Token | 批次身份必填 | `code:int`、`data.extract_result:array`；含 `state`、完成时 `full_zip_url`、失败时错误信息 | HTTP及业务码分别检查；pending/running不等于完成；done后仍需取回和本地核验 |
| `GET` 到 `full_zip_url` | Python；结果短期地址，不转发 API Token | 已验证的供应商结果地址 | 原始结构文件、图片等结果包 | 下载/重定向校验域名和公共网络地址，限制字节及解包资源；供应商完成不等于正式发布 |

上述仅为已查证核心字段，完整供应商错误枚举及请求选项以官方文档和真实响应为准，不编造稳定错误码。官方单批容量与地址期限是供应商能力，不等于平台默认额度，更不能替代管理员配置。

### 5.2 技术调研实证：哪些能力已经确认

2026-12-04 在公开文档检索之外，直接 GET 官方 API 页面、官方生态仓库说明、PyPI 发行元数据和 wheel（Python 发行包），在内存读取源码并校验 wheel SHA-256，没有安装包或提交解析任务。保留的源码是未经改写的调研引用，许可证一并保存；不是本项目运行代码。证据入口为 [manifest.json](evidence/pdf-research-2026-12-04/manifest.json)，官方页面可检索文本为 [official-api-text.txt](evidence/pdf-research-2026-12-04/official-api-text.txt)。

**结论：公共 API 的调用链在协议层可行；“直接使用现成 Loader 即满足全部要求”不可行。图表精确校对、实际解析质量和远端删除尚未证明，不应宣布 S2 已完成。**

| 调研项 | 确认事实及依据 | 对方案的影响 |
| --- | --- | --- |
| API 类型 | 官方精准解析 v4 返回 Markdown/JSON 的 ZIP；轻量 agent API 只返回 Markdown，限制也更小 | 本片明确使用带 Token 的精准解析，禁止无 Token 时自动回退 flash |
| SDK 身份 | 官方 [MinerU-Ecosystem](https://github.com/opendatalab/MinerU-Ecosystem)列出 Python SDK；PyPI `mineru-open-sdk 0.2.5`，Python >=3.10，仅声明 `httpx>=0.27` 运行依赖 | 兼容本项目 Python3.12/httpx0.28.1 的声明范围，无需安装本地 `mineru` 引擎包；发行包名与导入名 `mineru` 不同，不能共装同名模块后凭 import 判断来源 |
| LangChain 包 | `langchain-mineru 0.1.3` 声明 `langchain-core>=1.2.18`；本项目已升级至1.9.0，满足该下限 | 版本下限已满足，但结构化字段仍未保留，不能直接采用Loader |
| Loader 输出 | 实际 `MinerULoader._result_to_page_content` 仅取 `markdown`；metadata 不含 content_list、images、bbox、task_id | 即使 precision 模式也不满足图表块协议；不是配置一个参数即可解决 |
| Loader 默认行为 | 默认 `mode="flash"`；`split_pages=True` 会把 PDF 拆成单页文件并逐一解析；页范围本地解析只实现单页/连续范围 | 不能拿默认示例做正式接入；单页拆分不等于保留跨页表和原任务身份，也不能照搬其范围解析器处理逗号列表 |
| SDK 结构能力 | `ExtractResult` 有 content_list、images、markdown、原始 ZIP；`_zip.parse_zip`保留content_list字典，但不把middle对象JSON暴露为专用结构字段 | 原始结构可以接到业务适配层；页尺寸/旋转及单元格坐标是否可得必须检查真实结果包，不以开源文档推定公共API输出 |
| SDK 恢复缺口 | `_upload_and_submit`取得batch_id后先读文件并PUT，最后才返回ID；get_batch完成时还自动下载解析ZIP | 一行submit无法在上传前让业务持久化ID；查询和下载也需解耦，保持分阶段状态 |
| SDK 资源边界 | 默认下载follow_redirects并一次读取response.content；ZIP逐项读取未设本项目配额，图片可含SVG；save_all调用extractall | 不直接用高层下载/保存方法处理供应商包；由平台做有界下载、路径/格式/像素核验 |
| 指定页解析 | 当前官方上传及URL批量参数表均有 `file.page_ranges`，例 `2,4-6`；SDK FileParam.pages 映射到它 | 虽然供应商提供页范围能力，LearnWeave 首版按用户决策不采用；失败重试完整原件，避免结果拼接复杂度 |
| API 限制 | 官方标注单文件200 MB、200页；上传地址24小时有效，具体上传接口单次50项；概览表却写批量200项；每天1000页最高优先级，超出降低优先级 | 按具体接口较严限制设计；1000是优先级额度，不是可承诺的免费量或平台日硬上限。MB字节定义待确认，平台继续保守、可配置，不能混当MiB |
| 取消和保留 | 当前页面有错误码-60014“运行中的任务暂不支持删除”；未查到可调用删除/取消接口和明确副本清理期限 | 不能承诺即时终止远端或全链物理删除；仅保证平台撤权与本地清理，远端状态单独未知。上传URL的24小时不是资料保留期限 |

发行包精确哈希和下载地址见 manifest。官方仓库 main 的 pyproject 仍显示0.1.1，而 PyPI 发布0.2.5；本次判断依据**实际发行 wheel**，不将 main 当0.2.5源码。GitHub树API因限流返回403；猜测的测试文件路径返回404，不据此断言上游没有测试。

### 5.3 当前约束下是否为最佳实现

判断：**当前更合适的是 v4 精准公共 API + 显式分阶段客户端 + 项目已有 LangChain Document，暂不直接采用 MinerULoader，也不自建通用 PDFLoader。** SDK0.2.5是已核对的公共API参考及可复用候选，但其高层方法不满足持久化钩子和资源边界；首片用已有httpx实现少量官方协议调用，是为恢复要求引入的薄适配，不是自研OCR。若未来SDK提供申请/上传分离、原始状态查询和安全下载钩子，再替换这层客户端。

这修正了前文“优先复用Loader即可”的假设，不改变公共API方向。若必须只使用现成SDK公开方法且不允许任何补充调用，当前无法承诺达到故障恢复与有界取回要求；需要上游扩展或另行核验支持这些能力的版本。

调用身份取得后，先把 batch_id、平台 job/attempt、原件摘要及配置版本存入执行库，再上传。轮询只保存状态；done 后受控取回 ZIP，验证完整清单后再做页和图表映射。申请响应丢失时先通过已持久化身份查询对账，不自动重复创建供应商任务；无法确认状态时置为“状态未知”，由管理员核对后决定是否完整重试。`data_id` 不构成供应商幂等保证。

`extracted_pages` 只是供应商进度数，不是可发布正文检查点。整份任务尚未产出完整 ZIP 时不保留“成功页”解析结果；新 attempt 重新提交完整原 PDF，不在页面或服务端把不同 attempt 的页结果拼接。重试界面在调用前明确提示可能再次产生 MinerU 费用。供应商费用最终以账号实际计量规则和账单为准，平台不推断失败任务免费。

第二，公共API的`model_version`是模型选项，不必然是不可变引擎构建号。供应商若不提供精确版本，记录未知，不能宣称重试严格锁定同一底层模型；已知模型/输出结构变更后禁止直接拼接旧候选。严格的跨时间同引擎复用要求仍是供应商契约验证门槛，配置hash不能凭空制造供应商未公开的版本信息。

对于表格，供应商若只有HTML与表格整体区域，可解析安全的行列/rowspan/colspan并标明表头角色未知；**不能由表格bbox反推出每个单元格的真实bbox**。坐标未知时定位表格整体并进入校对，不伪造精确单元格高亮。跨页表可能被供应商合并，因此启用前须确认能保留各页部分的出处；没有出处则不得声称满足单页索引引用。

### 5.4 原 PDF 展示组件与现有接口衔接

采用 Mozilla [PDF.js](https://mozilla.github.io/pdf.js/) 的 `pdfjs-dist` 作为浏览器渲染候选，不用浏览器内嵌PDF阅读器承担区域联动。已查官方api.js和网络实现：支持字节输入、页面viewport缩放/旋转、带凭据请求，以及在服务器支持时使用Range。浏览器界面/构建尚未验证，不能仅凭文档确认运行完成。

2026-12-04 npm元数据返回6.5.438，Node要求 `>=22.13.0 || >=24`；用户提供的22.22.0满足该声明。该版本仅是候选，Vue3.5.12/Vite5.4.11/TypeScript5.5.4 的实际构建、worker资源路径、CMap/字体/WASM部署和目标浏览器仍待验证，不自动安装latest。

首片复用Java已有授权原件流，用带会话、`no-store`的fetch获取字节，传Uint8Array给PDF.js，不在本地持久保存；保留原件下载接口的attachment语义，因为程序读取字节不依赖浏览器导航展示。校对页使用 PDF.js 查看原页及与物理页号关联的文本/表格解析块，并支持编辑、确认/跳过。页面呈现细则见[前端开发规范](../frontend-design-direction.md)。不要求 bbox 联动或精确高亮。当前SourceController返回完整200流，没有实现Range，因此**不能宣称已按页网络加载**；先用有效文件大小及内存上限约束全量读取，只渲染当前/邻近页并释放旧canvas。若实测内存/等待无法达标，再补受控Range代理及206/Content-Range/416行为。

校对时学习者查看原 PDF 页面及同页可编辑解析内容，自行判断并选择修正后确认或跳过。页面呈现细则见[前端开发规范](../frontend-design-direction.md)。只改解析修订，动作绑定读取时的基线版本；提交冲突返回当前版本并要求用户重载/重新校对。首版只做页码对应，不依赖供应商 bbox 坐标，也不要求区域叠加或精确高亮。

### 5.5 离线核验与剩余可行性门槛

[离线脚本](evidence/pdf-research-2026-12-04/offline-check.py.txt)从留存源码提取受检方法，只用标准库与合成ZIP/假API；无联网、无真实文档、无Token。初次运行因提取方法注解缺少FileParam名称失败，补齐类型占位后重跑，8项断言通过，实际结果见[offline-check-results.json](evidence/pdf-research-2026-12-04/offline-check-results.json)。这些断言证明字段投影和恢复缺口，不证明线上识别准确率。

```powershell
# 在仓库根目录重放离线证据；只执行已审阅的标准库调研脚本，不安装包。
@'
from pathlib import Path
p = Path('docs/M2/evidence/pdf-research-2026-12-04/offline-check.py.txt')
exec(compile(p.read_text(encoding='utf-8'), str(p), 'exec'))
'@ | python -
```

小样本测试已完成第一份样本。探针复用已有 `ai-service/config/application-local.yaml`，无需新增配置文件。请在该文件现有顶层增加以下配置并填入Token：

```yaml
mineru:
  apiToken: "在这里粘贴 MinerU Token"
```
本机探针配置仅用于已完成的技术测试，不是产品运行配置方案。产品运行时由管理员平台配置页录入/轮换 MinerU 密钥；后端加密保存并仅在执行时提供给 Python，读取页面只显示密钥已设置状态，绝不回显。检索 TopK 也从管理页面配置，属于召回参数。真实测试PDF放入被忽略目录 `ai-service/.local/mineru-probe/`；不要发送Token。S2启用门槛为：文本/合成扫描/混合样本结构解析；完整/损坏ZIP故障恢复及整文件重试提示；安全取回图表；PDF.js逐页校对浏览器联调；配置权限和密钥脱敏；确认供应商保留/删除边界并如实说明。复杂真实扫描质量留待后续真实联调，不作为字段发现前置。

<a id="pdf-live-sample"></a>

### 5.6 第一份真实公共 API 样本结果（2026-12-05）

用户提供的23页 PDF 已经由 MinerU v4 公共 API 完成处理。原件每页均可通过 `pypdf` 提取到文本，6页含PDF图像对象；因此归类为“文字可选 + 含嵌入图像/表格”的样本，**不代表纯扫描或页间OCR混合样本**。服务端任务状态为 `done`，返回结果 ZIP 有29项：4个JSON、1个Markdown、1份PDF副本和23张JPG。结果、原件及Token都留在被Git忽略的 `ai-service/.local/mineru-probe/`；仅摘要保存在 `sample-structure-summary.json`，不含正文文本。

| 观察项 | 本次观察 | 设计含义 |
| --- | --- | --- |
| 页覆盖 | 23页；`page_idx` 与 `page_no` 均从0到22连续 | 适配器需显式映射为产品物理页1到23，不能把供应商0基页码原样展示 |
| 内容块 | text 120、header 22、footer 22、page_number 22、table 9、image 7、equation 7；209块均带四元bbox | 保留供应商原类型，并通过受控映射将 equation 映射为 formula；列表位置可派生页内顺序 |
| 图片资产 | 23张JPG；content_list 引用22个资源路径且本次均找到 | 存储关联至少需要 `assetKey` 和来源块；ZIP内有1个未被这些字段引用的图片文件，须确定保留或丢弃规则 |
| 表格 | 9块中8块有字符串 `table_body`，8块有 `img_path`；1块无结构正文/图片路径；均有整表bbox | 首版保存可用的原始HTML/表格正文与整表图片关联；缺正文时必须打质量标记。无单元格bbox、表头单元格语义或可依赖的th标记 |
| 页尺寸与坐标 | `layout.json` 有PDF页尺寸（首张595×841）；`model.json` 有page_no、width、height。内容bbox未声明单位/原点，且版面图像尺寸与PDF点尺寸不同 | 归档供应商bbox和坐标基准；在做坐标换算并与原页逐页对照前，只能把坐标当供应商原始数据，不能用于浏览器精确高亮 |
| 质量/方法 | content_list没有逐块OCR方法、OCR置信度、旋转字段或校对状态。model布局检测另有score | score不是OCR置信度；`pageStatus`、`reviewStatus`、`qualityFlags`由平台流程产生，缺失的供应商值不能补造 |
| 结果包 | ZIP含一份原PDF副本 | 生产适配器需检查是否保留该副本，避免重复落库/扩大保留范围；仍以平台原件为权威 |

本次只完成协议连通和字段探查，没有逐页人工核对识别准确率，也未控制 `model_version` 做对照。**当前字段决策因此收敛为：**解析归档保存原始结果文件；最小内容块保留 `providerType`、`pageIndex`、列表派生的 `ordinal`、`text`/`tableBody`、原始 `bbox` 加坐标基准、`assetRefs` 和版本关联；平台另行维护任务/页状态及质量/校对状态。置信度、单元格坐标、自动图片描述、OCR来源、旋转、阅读顺序质量等不列作供应商必填字段，直到其他样本证明可靠并且需求实际使用它们。LangChain `Document.metadata` 仅携带索引所需的来源修订、页、块、bbox基准和资产引用。

### 5.8 同页文字、图片与表格字段关系（2026-12-05）

无需再次调用公共API：此前完成处理的23页真实PDF及其本地结果ZIP已经包含同页混排，现直接对结果结构作字段核验，避免重复外发原件。原PDF第14页在本地有可提取文字和一个嵌入图像对象；对应 MinerU `page_idx=13` 同时返回 text、table、image 块。该页每个块均带四元 `bbox`；table 块含字符串 `table_body`、表格图片 `img_path` 与 caption/footnote 列表，image 块含图片 `img_path` 与 caption/footnote 列表。图片路径在ZIP资源清单中可解析。供应商页索引从0开始，与原PDF物理页序一致；平台保存时应映射为用户可见的14页，并保留供应商原值以便审计。

这确认了字段之间的**结构关联方式**：块由 `page_idx` 归属到页，列表位置派生页内 `ordinal`，`type` 区分 text/table/image/equation 等块，图片和表格渲染资源通过 `img_path` 引用，`bbox` 描述块区域。它没有提供跨块稳定ID或直接父子关系；不得推断图注必然属于某张图片，也不得把排序位置当跨版本稳定标识。HTML表格的单元格结构仍需从 `table_body` 解析或作为原始HTML保存，不能假定供应商提供单元格级坐标。

本次**只确认原始字段存在、同页归属及资源引用可连通**，没有人工核验 bbox 与原页的几何精度，也未确定 bbox 坐标系、方向/裁剪变换。因而字段模型可以冻结为页号、块序号、类型、文本/表格正文、原始bbox（带明确的“供应商未确认坐标基准”状态）、资产引用与修订关联；页面精确高亮仍须在PDF.js联调时单独验证，不能因同页字段齐全就宣称定位准确。未发现需要为同页混排新增必填供应商字段。

### 5.7 合成纯扫描与混合页结果（2026-12-05）

为验证扫描路径，又生成两份不含真实资料的本机合成PDF，并通过同一MinerU v4公共API探针执行：

| 样本 | 输入核验 | MinerU 输出核验 | 结果 |
| --- | --- | --- | --- |
| 纯扫描 | 2页；每页只有一张整页JPEG；`pypdf`逐页提取文字数为0 | 0基页号0、1连续；8个text与2个table块；两个表格均有正文、图片引用和bbox | 9/9个预设合成词找到 |
| 页间混合 | 3页；可选中文字数为97、0、100；第2页是整页图片 | 页号0、1、2连续；9个text、1个header和1个table块；扫描页有表格正文、图片引用与bbox | 3/3个预设合成词找到 |

PDF和MinerU结果包留在被Git忽略的 `ai-service/.local/mineru-probe/`。结构和核验摘要见 `synthetic-test-summary.json`。这些简单清晰的电脑排版样本证明本账户的v4链路能对整页图片执行OCR并返回基本文字/表格结构；**它们不证明真实纸张扫描的准确率**。本次未测试手写、倾斜/旋转、低分辨率、同页文字与图像交叠、指定 `model_version` 对比或单页错误率；API内容块仍没有逐块OCR来源和置信度。

因此当前已有：可搜索文字并含图表的真实PDF一份、纯扫描合成PDF一份、页间混合合成PDF一份；同页文字、图片和表格的字段共存已由真实PDF第14页覆盖，字段发现阶段无需为此再调用API。仍未完成的是 bbox 坐标映射/页面高亮联调、真实扫描质量及逐页逐表人工准确率评估；这些属于后续质量与界面验收，不是当前确认字段集合的前置条件。

## 6. 接口设计

表中 `{id}` 均为公开 UUID；大小为整数 bytes，页号对用户为从 1 起的物理页。下表区分当前已实现路径与待现场验证事项；完整响应外壳以[Java API](../api-java.md)及源码为准。

### 6.1 学习者接口

| 方法与路径、状态 | 用途/调用方与鉴权 | 核心入参：类型、必要性、约束 | 核心出参 | HTTP 与业务含义 |
| --- | --- | --- | --- | --- |
| `POST /api/v1/collections/{collectionId}/source-uploads`；已实现 | 前端准备上传；登录且拥有集合，写操作沿用 CSRF/Origin | `fileName:string`、`byteSize:long` 必填；PDF另需 `externalProcessingConsent:boolean=true`；`Idempotency-Key:string` 必填 | 上传登记、配置版本与额度快照、受限上传授权 | 201新登记/200重放；413 `SOURCE_TOO_LARGE`；415 `UNSUPPORTED_SOURCE_FORMAT`或未启用；409异体冲突；其余依Java API |
| `POST /api/v1/collections/{collectionId}/source-uploads/{uploadId}/complete`；已有 | 前端确认；同一所有者 | 必填空对象 `{}`；服务端按登记快照核验，不接受客户端改限额 | 来源/快照/任务身份及受理状态 | 成功码沿当前实现；PDF 完整 Schema 待补；404 无权，409 状态冲突，422 实物不符，503 存储故障 |
| `GET /api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}`；已实现 | 前端查状态；来源归属验证 | 路径 UUID 必填且同属来源 | 当前任务状态和失败码；PDF候选另用校对读取接口 | 200；401/404；503 |
| `POST /api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}/retry`；已实现 | 用户显式重试；登录所有者 | 空对象；失败PDF创建完整文件新attempt，不复用页结果 | 新任务及历史尝试关联 | 受理/复用按当前接口；失败不可重试409；需再次调用时前端提示可能计费 |
| `GET /api/v1/sources/{sourceId}/versions/{versionId}/original`；已有 | 原页核对；登录且可读来源 | 路径 UUID 必填、匹配归属 | 受控原件流 | 200；401；404；503，不公开 OSS key |
| `GET /api/v1/sources/{sourceId}/versions/{versionId}/processing-jobs/{jobId}/pdf-review/artifacts/{artifactId}`；已实现 | 前端读取校对/正式图表；登录且拥有来源 | 路径身份必须匹配当前候选或已发布引用 | 私有OSS派生内容流，`no-store` | 200；404无权/不存在；冲突或存储错误按API错误模型 |

PDF准入能力、校对候选读取、页提交与发布路径已实现；校对提交以 `expectedVersion`、`pageNumber`、`reviewStatus` 和块编辑列表做CAS。逐项字段以 `SourceController`、`SourceImportService` 和 [Java API](../api-java.md) 为准，真实HTTP/DB联调仍需执行。

### 6.2 服务间接口

| 方法与路径、状态 | 用途/鉴权 | 核心入参 | 核心出参 | HTTP 与业务含义 |
| --- | --- | --- | --- | --- |
| `GET /internal/v1/source-processing-inputs/{jobId}`；已有 | Python 取原件；服务身份 + `X-Task-Token`，验证 attempt/租约 | `attempt:int` 必填正数；job UUID | 原件字节流；按快照大小及摘要核验 | 200；404/409/410 失效或撤权；503 依赖故障，具体沿代码 |
| `GET /internal/v1/source-processing-inputs/{jobId}/configuration`；已实现 | Python受理任务取冻结配置；服务Bearer + `X-Task-Token`及有效PDF租约 | job UUID、`attempt:int`必填 | `configVersion`、`mineruModelVersion`、`limits`、短时明文`mineruApiKey` | 200 `no-store`；401/404/503；凭据不能写日志 |
| `POST /internal/v1/pdf-tasks`；已实现 | Java派发Python持久worker；服务Bearer | v2 schema、job/version、attempt、leaseToken、媒体类型、输入/配置摘要必填 | 202持久受理状态 | 409冲突；422输入无效；503依赖不可用 |
| `POST /internal/v1/pdf-review-candidates/{job}/{attempt}`及`/failure`；已实现 | Python回传候选/失败；服务Bearer + `X-Task-Token` | 候选须匹配来源、尝试、配置与原件摘要 | 接收或稳定失败状态 | 202；冲突/无权/资源超限按业务错误码 |
| `POST /internal/v1/source-processing-inputs/pdf-review-candidates/{job}/{attempt}/artifacts/{artifactId}`；已实现 | Python上传派生图；服务Bearer、任务token | PNG/JPEG字节、页号、宽高和SHA-256必填并按快照限额校验 | Java登记、私有OSS持久存储及额度结算 | 202；404撤权/不匹配；409冲突；413超限；503存储故障 |

`jobId` 与 `attempt` 是跨服务稳定身份；同身份异输入/配置冲突必须拒绝。当前完整候选作为一个受限结果提交，学习者按页读写校对状态，CAS冲突后刷新候选。

## 7. 实现总览与逐步实施

职责顺序是：前端展示能力 → Java受理/冻结配置 → Python持久worker取原件 → MinerU公共API → Python规范候选 → Java接收/OSS派生件 → 学习者校对 → Java事务发布/请求索引。下列步骤解释由需求与风险推导出的实现顺序；当前代码入口和验证状态汇总在第9.2节，旧草案中“未来/待新建”的文件名以现存源码为准，不可照旧复制新建。

### 步骤 1：留存基线，确认没有隐形 PDF 入口

操作：只读检查现有文件，不修改运行代码。在仓库根目录的 PowerShell 执行：

```powershell
# 留存真实提交；未提交文档要另记，不能把 HEAD 当未来实施版本。
git rev-parse HEAD
git status --short
# 同时查实验与业务入口，判断是否真的存在调用关系。
rg -n 'pdf_text|application/pdf|source-processing-1|MAX_BYTES' ai-service/app business-backend/src/main/java/com/example/learnweave/content
```

预期：能看到文本协议与常量，PDF 实验没有进入当前处理路由。若输出不同，先以新源码修订第 3 节，禁止按过期教程覆盖已有实现。

### 步骤 2：先验证公共 API 客户端与真实结果

操作：按第5节已核对的SDK/Loader结果，选v4精准解析和显式分阶段客户端，不直接安装当前不兼容的LangChain集成。不要安装本地 MinerU 引擎、模型或GPU依赖。`ai-service/requirements.txt` 与 `requirements.lock` 只在确定客户端及兼容版本后修改，当前待执行。

探针复用已有 `ai-service/config/application-local.yaml` 中的 `mineru.apiToken`，不新增专用YAML。只对用户确认可外发的样本调用公共API；结果写入被Git忽略的 `ai-service/.local/mineru-probe/`，不进入业务数据库。

在未来 `ai-service/app/mineru_adapter.py` 中实现：申请上传 → 立即持久记录batch_id、data_id与平台job/attempt映射 → 上传已核验原件 → 轮询同批次 → 下载并核验结果。完整SDK/HTTP实现代码待客户端、账户能力及Schema核实后补入，本段为设计说明。data_id仅是关联字段，不能未经查证当幂等键。申请响应丢失且拿不到供应商身份时记录提交未知，禁止无限自动重发。

四类样本逐份记录输入摘要、服务API/模型选项、返回模型标识（未提供则未知）、原始结构输出和人工预期。公共API不保证与开源包输出相同，不能照搬本地do_parse的字段或模型锁版方式。下载ZIP需限制压缩/解压字节、条目数、单文件体积，拒绝绝对路径、目录逃逸及符号链接。

通过门槛：四类样本能提供所需结构且正确映射页码；结果缺字段明确转校对；原件、结果URL和Token不进入日志；重启能继续轮询同任务。原有本地SDK源码扫描脚本已移除，因为不能证明公共API兼容。

### 步骤 3：把限制变成受理快照

未来修改 `SourceAcceptancePolicy.java`、`SourceImportServiceImpl.java`、`SourceStorageProperties.java`（路径均在 `business-backend/src/main/java/com/example/learnweave/content/` 对应 `service/impl/` 或 `config/`）；新增配置存储/服务/管理员页面的完整代码待 M7 配置基础实现。

先实现配置注册字段、类型/单位/范围校验和版本发布，再让上传能力返回有效值。登记保存受理时的版本与值，确认、读取、Python 下载和执行都使用该快照。上传申请不能让客户端提交自选更宽限额。管理员并发保存使用 CAS（比较并交换：只有基线版本仍有效才更新）；恢复历史配置也是新版本。

上传和处理限额以服务端能力响应为准；缺少配置时不得宣称功能可用，也不得将 20/50 MiB 作为有效兜底值。运行环境硬上限可以更严格，但冲突必须在配置发布时拒绝或显示待应用，不暗中宣布更大值已生效。

自查：受理后降低上限，旧上传完成仍按旧快照，新申请按新值；重启后结果一致。历史资料读取不能因降低新上传上限而失效。失败定位依次查配置版本、登记快照和消费者应用状态，不改客户端常量“修复”。

### 步骤 4：先做 v2 协议，再写适配器

未来修改 `ai-service/app/source_processing.py`、`ai-service/openapi.json`、`SourceProcessingResult.java` 和 `SourceProcessingClient.java`；新增 JSON Schema 的位置需沿工程规范确定，**完整模型/Schema 与校验代码待补**。

明确 v1 文本仍按原摘要规则验证，v2 单独分支。v2 至少包含来源快照、任务尝试、配置摘要、总页数、各页状态、规范块、派生清单和结果摘要。块的 `kind=text/image/table` 决定互斥字段，不能接收任意字典后忽略未知字段。全部页有明确状态且至少一页可用才允许发布。

规范文本投影决定字符位置：Python 的码点与 Java/浏览器 UTF-16 下标不同，包含表情的固定测试向量必须一致。无文字图片允许空投影，不能为满足“非空”偷偷填入假描述。表格结构和图片清单进入 RFC 8785 规范 JSON 摘要；普通 `json.dumps(sort_keys=True)` 不能直接宣称符合该规范。租约、短期 URL 和 OSS key 不属于内容摘要。

协议完成门槛：Java/Python 固定输入产生相同规范字节及 SHA-256；v1 回归不改历史摘要；不支持 v2 的消费者阻止启用 PDF。未通过前不打开准入开关。

### 步骤 5：公共 API 任务、页映射与结果适配

未来在 `ai-service/app/` 新建 `mineru_adapter.py`、`pdf_processing.py`，调整 `source_processing.py` 为媒体类型路由；完整实现待步骤2完成后补入。Java仍只调用Python任务协议，不直接保存供应商结果为正式修订。

先验证原件字节、摘要、页数及加密，再外发。公共API负责解析和OCR，平台验证返回的文本、扫描和混合页覆盖；不能假设可控制供应商内部逐页算法。混合页有文本冲突、坐标缺失或疑似遗漏时转校对，不能把两个候选简单串联。

持久状态区分申请、上传、等待供应商、下载、核验和待发布。网络超时先查询已保存的供应商任务，429按官方返回退避并受总期限限制。平台限制上传/下载/解包/图片核验的本地资源；不能声称平台进程限额约束了供应商内部执行。

将供应商页索引按原文件及实际提交范围映射到物理页，验证旋转/裁剪框与区域坐标。缺字段不能编造坐标或OCR来源。现成LangChain集成若丢失这些字段，换用SDK/HTTP原始结构结果，再做业务映射；不强制自行实现Loader。

完整 attempt 只在结果包全部取回并校验后保存完整候选及配置依据。未完成/损坏结果不生成可复用页检查点；学习者确认重试后创建新 attempt，完整提交同一不可变 PDF，并提示可能再次计费。普通刷新和校对复用已校验候选，不再次调用 MinerU。

### 步骤 6：保存图片和表格，而不是保存 Markdown 路径

未来扩展 `OssSourceFileStorage.java` 与派生存储专责组件，追加 Java Flyway 和 Python Alembic 迁移。迁移编号在实施时读取当前最大值，不改 V1～V12 或已有 0004。`content_artifacts` 的设计不等于表已落地，必须先检查实际表和迁移。

图片处理顺序是：验证引擎路径处于任务目录、拒绝符号链接 → 检查资源与可见区域对应 → 安全解码并重新编码 PNG/JPEG → 计算最终字节摘要 → 任务内幂等登记 → 限定对象上传 → Java 核验 → available。若内嵌资源不是实际显示内容，改为页区域裁剪。原始文件名和引擎路径不参与对象键构造。

对象键由 Java 构造为 `learnweave/sources/{uploadId}/artifacts/{jobId}/{artifactId}`。正式块只存 artifact 身份和引用，图片字节放私有 OSS；禁止把 base64 放进数据库正文或向量元数据。扫描整页只是 OCR/校对输入，不重复成为正文插图。

表格保存单元格行列、跨度、表头角色、文字、页与区域及质量，检查重叠占位和越界；未知缺失不能转成 0。保留表格预览图供核对，原始 HTML 仅作为受控候选，不直接渲染。跨页默认分成 tablePart，仅在证据可靠时关联逻辑 tableId；首片索引仍单页。

`content_revision_artifacts` 将来源/版本/修订/块和 artifact 显式绑定，发布校验同 owner、同来源、同任务且 available。历史修订引用不能因新修订发布而被删。容量按派生件预留/结算/释放幂等记账，不能拿原件额度当派生图额度。

失败排查：上传成功但 DB 未确认时按同一 `clientArtifactId` 重放，先查询并核验已登记对象；不要重新发明新 key。receiving 不得进入正式正文，取消后等待写入授权失效及宽限，再回收并复查迟到写入。

### 步骤 7：持久页候选、校对与事务发布

未来修改 `SourceProcessingDispatcher.java`、`SourceProcessingResultServiceImpl.java` 及 `ai-service/app/main.py`，新增正式页记录与执行页候选。Java 的业务状态唯一写入权不变，Python 只写独立执行库。

完整候选保存原件摘要、配置/引擎版本、全部物理页映射、结果摘要和质量/结构校验。新 attempt 不复用前次未完成结果；用户取消后不在后台自动复活。需要校对时进入 `stage=awaiting_review`，清执行租约、释放执行槽，使用独立审核期限。旧 worker 此后不能写入覆盖校对结果。

校对带基线版本，用户并发编辑返回 409。对照图必须走候选授权，不凭管理员身份任意读。发布前在事务外完成有界结果与图片校验，事务内沿现行统一锁序重验 owner、来源 epoch、任务尝试/租约或校对版本、摘要和页覆盖；写修订/块/图表引用、切活动解析指针并登记索引请求。同 job 同摘要返回原修订，异摘要 `RESULT_CONFLICT`。

不要照抄旧设计中某段锁顺序而忽略实际删除路径：涉及容量预留时按现行账号/usage/来源等统一顺序；无容量变更的结果发布只锁所需根和任务，不反向获取 usage。具体 SQL、锁覆盖与并发测试必须随完整实现提供。

### 步骤 8：授权阅读与索引扩展

未来修改 `frontend/src/components/CollectionSourcesPage.vue`、`frontend/src/api/sources.ts`，新增独立图文阅读/校对组件；具体完整组件待正文接口定稿。本篇不提供模拟页面或假成功数据。

正式图片访问先经 Java 验证来源、修订和真实引用，再签发短期 GET URL；过期重新授权，失败如实显示。私有 URL 不进入 localStorage、普通日志或持久正文。没有图注时说明“来源第几页图片”，不虚构图片语义。表格按受控单元格结构渲染，不注入引擎 HTML。

短期 URL 在撤权后可能到期前仍能访问；要求逐次即时鉴权的场景使用 Java 流式代理。已下载内容无法远程收回。两种访问方式的成本不同，不能用“私有 bucket”推导签名 URL 即时失效。

S3 只能消费 Java 已发布修订：质量合格的原图注/OCR 可以入索引，纯图片不造向量文字，未核实 AI 解图默认排除。表格按单页行组切分，保留表头/单位上下文，引用指向真实单元格。页眉页脚过滤只影响索引，不改正式正文；跨噪声边界断片，防止引用伪装连续正文。修改现有索引相关代码前另行核对其当前契约和测试入口。

## 8. 端到端时序与恢复边界

```mermaid
sequenceDiagram
  actor U as 学习者
  participant J as Java 业务服务
  participant O as 私有 OSS
  participant P as Python 执行服务
  participant W as MinerU 公共 API
  U->>J: 申请上传并冻结配置
  J-->>U: 登记与短期写入授权
  U->>O: 上传原件
  U->>J: 确认上传
  J->>O: 有界核验原件
  J->>J: 提交来源与任务
  J->>P: 按任务和尝试受理
  P->>J: 授权读取原件
  P->>W: 上传已授权原件并请求解析
  W-->>P: 任务进度与结果包地址
  P->>P: 持久保存完整候选及校验摘要
  P->>J: 登记派生件
  P->>O: 限定对象上传
  P->>J: 确认完成并提交结果
  alt 不确定页
    J-->>U: 待校对范围与授权对照图
    U->>J: 基于校对版本提交修正
  end
  J->>J: 重验授权与任务并事务发布
  J-->>U: 可读修订及独立索引状态
```

- 受理响应丢失：查询同 job/attempt；异体冲突不能当作重试成功。当前 v1 短期结果缓存不能直接满足 PDF 长执行恢复，必须扩展持久状态。
- 整文件结果失败：不发布部分 ZIP/页结果；用户确认后新建完整文件 attempt，并提示可能再次产生供应商费用。
- 进入校对：释放本地执行资源，审核超时明确失败；用户仍可下载有权限的原件。
- 来源删除：即时阻止读取与发布，随后清理平台原件/候选/图表/索引/导出副本；供应商取消、删除接口及保留承诺尚待核实，远端清理状态未知时不得报告全链删除完成；失败显示 blocked，不以“已撤权”冒充“已物理删除”。
- 回退：先关新 PDF 入口/执行开关；保持 v1 及已发布 v2 的读取。回退代码若不能读 v2，应先关闭相关读取入口，不能忽略图表字段或删历史数据。迁移不通过删除新表来伪装可逆。

## 9. 验收与验证记录

### 9.1 准备可重复样本

未来在 `docs/M2/evidence/pdf/` 保存脱敏合成样本清单及报告，每项记录 SHA-256、生成方式、预期页数、人工核对文字/单元格、图像区域和误差判定规则。样本集版本和引擎配置版本分开记录。不要提交用户私人 PDF、签名 URL 或密钥。

四类主样本分别是：纯文本中英文及 SQL；纯扫描；文本页与扫描页混排；同页文本加含字截图。额外覆盖旋转/裁剪框、空白、模糊、图片遮挡、合并单元格、多级表头、跨页表、负数/单位/NULL、重复页眉和页边真实标题。此为待构建样本，当前没有虚构文件或预填分数。

| 关联 AC/边界 | 步骤和预期可观察结果 | 实际结果与状态 | 目标证据位置 |
| --- | --- | --- | --- |
| AC-R9-01 | 导入四类主样本；扫描文字无遗漏/重复，物理页和区域能回查；逐字/逐格人工核对 | 待执行；没有真实公共API 输出 | `evidence/pdf/sdk/` |
| AC-R9-02 | 注入空白/模糊/坐标未知/表格错列；显示待校对，未核验内容不入正式索引 | 待执行 | `evidence/pdf/review/` |
| AC-R9-03 | 完整 ZIP 前中断、ZIP损坏、取消后迟到完成；确认不发布部分结果，显式重试创建新 attempt 并完整上传，UI提示可能再次计费 | 待执行 | `evidence/pdf/recovery/` |
| AC-R9-04 | 修改页候选并发布；旧修订不变，新索引未就绪不显示可检索；旧引用识别历史 | 待执行 | `evidence/pdf/revisions/` |
| AC-R9-05、AC-R10-01～04 | 限额边界、配置下调和管理员并发保存；前后端同版本，旧受理沿旧值，配置故障不伪装成功 | 待执行 | `evidence/pdf/config/` |
| AC-R9-07～09 | A/B 账号错配来源/修订/artifact；响应丢失/结果重复/异摘要；无越权、无重复结算、无半发布 | 待执行 | `evidence/pdf/protocol/` |
| 图表安全 | 路径穿越/符号链接、伪图、解码超限、HTML；拒绝危险载荷，正文仅存引用 | 待执行 | `evidence/pdf/artifacts/` |
| R18 | 删除后迟到写入、最后引用回收、OSS 故障、恢复墓碑；立即阻读且清理状态真实 | 待执行 | `evidence/pdf/deletion/` |
| 回归 | TXT/Markdown 受理、v1 摘要、索引引用、删除与取消不退化 | 待执行 | `evidence/pdf/regression/` |

实现后先执行现有测试，再新增覆盖协议、页恢复和授权等真实风险的测试，不把只调用自己实现的断言当充分证据：

```powershell
# 在 ai-service 目录、其已准备的 Python 环境中运行；数据库测试跳过不能记集成通过。
python -m unittest discover -s tests -v
```

Java 和前端完整验证命令沿各自目录规则、包管理器及新增测试清单补入；当前没有 PDF 测试类，不能编造一个可运行的类名。真实公共API、数据库、OSS、浏览器各层分开留证，替身通过不等于真实解析质量达标。

### 9.2 当前代码与验证记录

**工作区基线**：HEAD 为 `11bc72e3cf5eac3b11df297ca2145e1f82b69a19`，以下包含尚未提交的改动；不是该提交已交付全部 PDF 功能的声明。核验日期 2026-12-06。

- 配置/准入：Flyway V13、`PlatformConfigService*`、`PlatformSecretCipher`、`PdfProcessingLimits` 与 `PlatformConfigPage.vue` 保存版本化文件/处理限制、模型、密钥状态及TopK。上传值从服务端配置读取；PDF开关在密钥和加密配置满足后可启用。`PLATFORM_CONFIG_ENCRYPTION_KEY` 是服务部署密钥，不需要新增YAML或把API Key发到聊天。
- 任务/供应商：Java `SourceProcessingDispatcher` 将PDF任务按 `source-processing-2` 发给Python `/internal/v1/pdf-tasks`。Python受理时通过任务授权读取Java冻结配置，并加密保存短期执行凭据。`PdfExecutionStore` 与 Alembic `0005` 持久化attempt/batch/状态；`0006` 新增按配置计算的供应商等待截止时间。batch创建后先保存检查点再上传；未知提交状态不自动重新提交。
- 候选/派生资源：`mineru_archive.py` 有界校验ZIP；`pdf_normalization.py`、`pdf_candidate.py`、JSON Schema、`pdf_table.py`、`pdf_image.py` 将结构候选限定为文本/图片/表格。Python向Java提交候选和图片；Java按任务/来源授权核验，派生PNG/JPEG写私有OSS并预留/结算用户空间。删除链已加入派生图记录清理；真实OSS和额度联调未执行。
- 校对/发布：`SourceController` 与 `PdfReviewWorkspace.vue` 提供原页和解析结果校对、块/单元格编辑、确认/跳过及CAS版本；未处理页阻止发布。Java发布不可变解析修订、绑定图表引用，并在有文本时登记索引请求。前端构建通过，但真实浏览器流程未执行。
- 数据最小化：Java确认候选和派生资源接收后，Python只保留不含正文/图片/凭据的候选摘要，并清除执行库中的派生图片字节；失败或提交状态未知时清除密钥密文，避免执行凭据长期滞留。
- PDF预览：`PdfSourcePreview.vue` 使用 `pdfjs-dist` 6.5.438，按需加载当前页canvas、释放翻页/关闭后的资源；没有文字选择层或bbox区域高亮，符合首版要求。
- 本轮连接修复：FastAPI后台循环以 `transport` 参数调用 `process_pdf_once`，函数原先不接收该参数，导致每轮在worker入口抛 `TypeError`；现已修正签名，并将 transport 传至 MinerU 客户端。端到端替身也补上 batch 创建后先保存检查点的真实回调顺序。
- 当前限制：供应商等待期限持久化，并在worker重新领取任务时检查；单次在途HTTP请求的最大阻塞仍由客户端连接/读取超时约束，未实现远端取消，也无法撤回供应商已接收文件。跨attempt不缓存OCR页结果，失败后由学习者明确确认整文件重试。

依赖核对：npm 已确认 pdfjs-dist 6.5.438 的 Node 要求为 >=22.13.0 或 >=24，本机22.22.0满足；PyPI Pillow 13.0.0 要求 Python >=3.11，当前3.12满足。Pillow 的延迟解码及解压炸弹行为按 [官方 Image 文档](https://pillow.readthedocs.io/en/stable/reference/Image.html)核对，不能只检查扩展名或文件头后直接展示。

在已有 Python 环境与 Node/Java 环境中复核，命令分别在对应子目录运行：

```powershell
# ai-service：单元/替身及可选环境测试；不发起 MinerU API 请求。
.\.venv\Scripts\python.exe -m unittest discover -s tests -q
.\.venv\Scripts\python.exe -m pip check
# 仅复核本地既有 ZIP；这些是验证夹具限额，不代表管理员生效配置。
.\.venv\Scripts\python.exe tools/check_pdf_candidates.py .local/mineru-probe/result.zip --pages 23
.\.venv\Scripts\python.exe tools/check_pdf_candidates.py .local/mineru-probe/scanned-result.zip --pages 2
.\.venv\Scripts\python.exe tools/check_pdf_candidates.py .local/mineru-probe/mixed-result.zip --pages 3
# business-backend：真实 MySQL 测试按环境变量条件运行，跳过必须单列。
.\mvnw.cmd -q test
# frontend：构建与逻辑测试不代替浏览器验收。
npm run build
npm run lint
npm run test
```

| 验证 | 实际结果 | 证据与边界 |
| --- | --- | --- |
| Java 全测 | 102项，0失败/错误，24项跳过 | `business-backend/target/surefire-reports/`；MySQL真实迁移未验收 |
| Python 全测 | 47项，0失败，1项跳过；`pip check`通过 | 覆盖任务加密、batch检查点、候选回传、等待期限、派生图片总量限制、成功传输后清理私密正文/图片、ZIP/API替身、v2/表格/图片 |
| 前端 | build通过；8项测试通过 | PDF渲染分块约503KB，Vite有大chunk提示；未执行浏览器人工校对流程 |
| 既有真实ZIP离线转换 | 23页：224块/9表/22图；2页扫描：10块/2表/2图；3页混排：11块/1表/1图 | 全部页待人工校对；[机器摘要](evidence/pdf-candidate-validation-2026-12-06.json)，不代表识别准确率 |
| MinerU业务请求 | 本次未发起 | 复用本机既有结果包；沿用之前公共API探针记录 |

Java全测包含既有的预期错误日志；构建最终 `BUILD SUCCESS`。前端运行 `npm run build` 及 `npm run test` 均通过；build仍有PDF预览chunk约503KB的体积提示。

23页样本第13页有一个供应商 table 块既无 table_body，也无 img_path。它保留为结构未知的待校对块，不能伪造表格或算作已核实内容；后续校对发布必须阻止这类未解决结构自动进入正式索引。

### 9.3 未完成项

代码主链已经接入，但S2仍不满足验收完成条件：MySQL真实V13/V14迁移及Alembic 0005/0006数据库部署未验证；真实OSS写入、派生额度结算、删除与恢复未联调；浏览器上传→校对→发布→阅读未做端到端验收；本轮没有发起真实MinerU业务请求，也没有复杂真实扫描质量数据。教程第7节仍保留早期逐步实施草案中的部分“未来修改”表述和示例，尚未整理成逐文件完整可复现代码教程；使用时以9.2当前代码路径为准，不能照旧步骤重复创建文件。

配置 MinerU 密钥的产品入口是管理员平台配置页面；服务端必须先设置 `PLATFORM_CONFIG_ENCRYPTION_KEY` 为 Base64 编码的32字节随机主密钥。主密钥属于运维配置，不经页面管理，不提交仓库，不发到聊天。无需为本次离线复核配置或外发新凭据。

## 10. 术语表

| 术语 | 本篇定义 |
| --- | --- |
| OCR | 从页面像素识别文字的过程，结果可能有误，不能等同原文件已验证文字。 |
| SDK | 此处指公共API客户端封装，不能据此推断需要部署本地引擎。 |
| Loader | 将已验证内容转换成 LangChain 文档对象的加载器，不负责业务发布。 |
| Document | LangChain 的正文与元数据容器，不是 LearnWeave 的正式解析修订。 |
| 原件快照 | 本次导入的不可变原字节，重新解析不会覆盖它。 |
| 解析修订 | 绑定原件及处理依据、可供阅读和索引消费的不可变正式结果。 |
| artifact | 图片或表格预览等派生对象，具有独立授权、核验及清理状态。 |
| epoch | 授权代次，撤权后递增，使旧任务身份不能再次发布内容。 |
| CAS | 比较基线版本后才更新的方法，用于识别并发覆盖。 |
| 检查点 | 已持久保存且有摘要/配置依据的执行进度，恢复前必须核验兼容性。 |
| 供应商等待期限 | 从PDF任务受理起限制worker继续等待与轮询的时间；它不能取消已在MinerU运行的任务。 |
| 规范文本投影 | 从图文结构按固定规则产生的可引用文字序列，与图片语义理解不同。 |
| 物理页号 | 原 PDF 中从 1 起的实际页面序号，与印刷页码和局部批次索引不同。 |

## 11. 变更记录

- 2026-12-06，0.11：据当前工作区核对PDF真实调用链，修正worker入口参数不匹配；接入并记录配置等待期限；同步Java/Python/前端验证结果和真实环境验收缺口。教程逐文件复现代码仍待补全。

## 12. 设计原理自检

1. 为什么已有文本提取工具和页坐标类型仍不能直接打开 PDF 上传？
2. 为什么配置改变后旧上传必须保留受理快照，而前端能力响应不能作为最终准入依据？
3. 同页混合 PDF 为什么不能直接把文本层和整页 OCR 拼接？什么时候必须转人工校对？
4. 图片字节、表格结构、正式块和向量元数据分别放哪里，如何证明某图片属于当前修订？
5. 处理响应丢失、租约到期和来源删除分别如何恢复，哪些情况禁止复用旧页或发布旧结果？
6. 为什么短期 OSS 签名不提供即时撤权，什么需求会触发流式代理或多 worker 这一档复杂度？
