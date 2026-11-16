# 历史验收证据

> 更新：2026-11-16。这里只保留历史测试与验收的原始证据，不作为当前通过证明或产品要求。已被替代的比赛需求、赛题背景、复核清单和独立迭代计划已删除。

| 原路径 | 归档路径 | 原因 |
| --- | --- | --- |
| docs/archive/verification/m1-test-record.md | [M1 测试记录](verification/m1-test-record.md) | 历史验收，非当前通过证明 |
| docs/archive/verification/m4b-acceptance.md | [M4B 验收](verification/m4b-acceptance.md) | 历史验收，非当前通过证明 |

[冻结基线](baselines/README.md) 保存阶段 0 的原始 JSON、指纹与环境摘要，生成和验证命令仍为仓库根目录的 `scripts/stage0-baseline.ps1`。旧摘要存在模板展开错误且与 JSON 重复，已删除并停止生成，原始 JSON 内容不变。

历史记录中的 M1、M4B 是当时阶段编号，与当前 [模块划分](../modules.md) 的模块编号不对应。

根目录旧设计文档已移至 [现有运行参考](../runtime-current.md)，保留迁移需要的实现说明。原 `docs/requirements.md` 与 `docs/design.md` 的重复索引正文已删除，原路径复用为新的产品需求和系统设计。

验收记录中的旧路径或命令属于历史文本，不能直接作为当前运行指南；当前需求、模块和架构入口为 [文档治理](../README.md)。
