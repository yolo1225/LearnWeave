import { describe, expect, it } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import OverviewPage from './OverviewPage.vue'
import LearningPages from './LearningPages.vue'

describe('学习样例的真实性提示', () => {
  it('总览使用当前账号姓名，并明确区分样例与学习记录', async () => {
    const html = await renderToString(createSSRApp(OverviewPage, { displayName: '测试学习者' }))
    expect(html).toContain('你好，测试学习者')
    expect(html).not.toContain('林同学')
    expect(html).not.toContain('WEDNESDAY, NOVEMBER 26')
    expect(html).toContain('不代表你的学习记录')
    expect(html).not.toContain('SQL 入门学习指南')
    expect(html).toContain('正在加载资料集合')
    expect(html).not.toContain('你还没有资料集合')
  })
  it('学习工作区说明回答未调用 AI、进度未保存', async () => {
    const html = await renderToString(createSSRApp(LearningPages, { page: '学习工作区' }))
    expect(html).toContain('未保存到账号')
    expect(html).toContain('展示预置回答，不处理实际问题')
    expect(html).toContain('当前阅读位置仅用于页面演示，未保存')
  })
})
