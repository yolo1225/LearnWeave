/** UI-only capability descriptions. Empty records are intentional, never a fallback for real APIs. */
export const previewWorkspaces: Record<string, { description: string; heading: string; empty: string; groups: string[]; columns: string[]; action: { to: string; label: string } }> = {
  '/tasks': { description: '任务阶段、问题与恢复入口分别呈现。', heading: '本次样例任务', empty: '没有样例后台任务。学习样例不会创建上传、解析、索引或 AI 任务。真实来源任务请在来源详情查看。', groups: ['全部', '处理中', '需要处理', '已结束'], columns: ['任务', '阶段', '状态', '下一步'], action: { to: '/library', label: '打开真实资料库' } },
  '/admin/tasks': { description: '运行状态、失败分类和实际用量，费用未知保持未知。', heading: '任务运行记录', empty: '运行监控与费用聚合接口尚未接入。无可展示记录，实际用量和费用未知。', groups: ['全部', '运行中', '失败', '已结束'], columns: ['任务类型', '阶段', '失败分类', '用量 / 费用'], action: { to: '/admin/platform', label: '查看真实平台配置' } },
  '/admin/quality': { description: '内部检查、独立质量评测与学习效果分别记录。', heading: '评测记录', empty: '尚无评测样本、规则版本和原始结果。不能据此推断质量达标。', groups: ['内部检查', '独立质量', '学习效果'], columns: ['规则版本', '样本范围', '原始结果', '未知项'], action: { to: '/admin/embedding', label: '查看真实向量配置' } },
  '/admin/content': { description: '平台示例的授权范围、来源与发布状态分别维护。', heading: '平台内容', empty: '内容发布接口尚未接入。学习区样例仅为本地展示数据，未发布给任何用户。', groups: ['全部', '草稿', '已发布', '已撤回'], columns: ['内容', '授权范围', '来源', '发布状态'], action: { to: '/resources', label: '查看学习资源样例' } },
  '/mistakes': { description: '保留首次错误与辅助情况，原题重做不能覆盖独立验证记录。', heading: '需要巩固的问题', empty: '没有真实错题记录。SQL 样例不执行、不评分，因此也不生成错题。', groups: ['全部', '概念理解', '查询实践'], columns: ['题目', '错误类型', '首次记录', '后续证据'], action: { to: '/practice', label: '打开练习样例' } },
}
