import type { LearningAdapter, LearningSnapshot } from '../domain/learning'

const fixture: LearningSnapshot = {
  goals: [{ id: 'sample-mysql', title: '用 MySQL 查询解决实际问题', scope: '从 SELECT 到多表 JOIN，理解查询结果的来源。', background: '基础未知，允许先阅读。', routeConfirmed: false }],
  nodes: [
    { id: 'select', title: '读取与筛选', description: '认识表、列、WHERE 和排序。', resourceId: 'sample-select' },
    { id: 'join', title: '连接多张表', description: '从关系理解 INNER JOIN 与 LEFT JOIN。', resourceId: 'sample-join' },
    { id: 'verify', title: '独立验证', description: '用未见任务检查能否独立解决问题。当前评测服务未接入。', resourceId: 'sample-join' },
  ],
  resources: [
    { id: 'sample-select', title: '从一张表开始查询', summary: '把一个具体问题转换成可检查的查询。', quality: '设计样例 · 未经独立质量评测', sections: [
      { title: '先确定要回答的问题', body: '假设你需要找到所有在售商品。先确定数据来自 products 表，需要返回名称和价格，筛选条件是 status 为 active。' },
      { title: '选择、筛选与排序', body: 'SELECT 决定返回哪些列，WHERE 筛选行，ORDER BY 决定结果顺序。阅读查询时，把这三件事分别检查。', code: "SELECT name, price\nFROM products\nWHERE status = 'active'\nORDER BY price ASC;" },
      { title: '检查边界', body: '没有符合条件的记录时，返回空结果是正常情况。注意 NULL 与空字符串的含义不同；判断空值应使用 IS NULL。读完此节只记录阅读位置，不表示已经掌握查询。' },
    ] },
    { id: 'sample-join', title: '理解 LEFT JOIN：保留哪些行？', summary: '通过客户与订单，理解匹配关系与未匹配行。', quality: '设计样例 · 未经独立质量评测', sections: [
      { title: '从业务问题出发', body: '要列出所有客户及其订单，包括尚未下单的客户。关键在于“所有客户”：客户表是需要保留的一侧。' },
      { title: '写出连接条件', body: 'LEFT JOIN 保留左表的行。如果右表没有匹配记录，右表列为 NULL。同一个客户有多笔订单时，会产生多行匹配。', code: 'SELECT c.name, o.id AS order_id\nFROM customers AS c\nLEFT JOIN orders AS o ON o.customer_id = c.id;' },
      { title: 'ON 和 WHERE 的不同位置', body: 'ON 决定哪些右表行参与匹配，WHERE 在连接后筛选结果。把右表条件直接放进 WHERE，可能排除原本想保留的未匹配客户。用无订单客户和多订单客户分别验证。' },
    ] },
  ],
  tasks: [{ id: 'sample-left-join', title: '找出还没有订单的客户', description: '返回所有没有订单的客户的 id 和 name。允许先使用提示练习；提示后的结果不能作为独立验证证据。', schema: 'customers\n  id BIGINT PRIMARY KEY\n  name VARCHAR(100)\n\norders\n  id BIGINT PRIMARY KEY\n  customer_id BIGINT', starter: 'SELECT c.id, c.name\nFROM customers AS c\n-- 在这里补充查询', hint: '从 customers 做 LEFT JOIN，并用右表的主键是否为 NULL 判断没有匹配订单。' }],
}

/** No transport, credentials, uploads, SQL execution or business persistence. */
export const mockLearningAdapter: LearningAdapter = {
  mode: 'mock',
  async load() { return structuredClone(fixture) },
  async reply(_text, signal) {
    if (signal.aborted) throw new DOMException('已停止样例回复', 'AbortError')
    return '这是一条交互样例回复，未调用 AI，也未检索你的私人资料。你可以从右侧打开学习路线，阅读示例资源，再进入 SQL 练习。正式接入后，回答需要携带可追踪的来源与学习上下文。'
  },
  async runSql(taskId, sql) {
    if (!fixture.tasks.some((task) => task.id === taskId)) throw new Error('样例任务不存在。')
    if (!sql.trim()) throw new Error('请先输入 SQL。')
    return { status: 'not-executed', message: '样例状态已更新，SQL 未实际执行，未判分，也未写入业务服务。正式评测需连接隔离的测试数据库。' }
  },
}
