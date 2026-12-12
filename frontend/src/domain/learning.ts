/** UI display models. These are not a frozen business API contract. */
export interface LearningGoal { id: string; title: string; scope: string; background: string; routeConfirmed: boolean }
export interface RouteNode { id: string; title: string; description: string; resourceId: string }
export interface LearningResource { id: string; title: string; summary: string; quality: string; sections: { title: string; body: string; code?: string }[] }
export interface Message { id: string; role: 'user' | 'assistant'; text: string }
export interface Conversation { id: string; title: string; messages: Message[]; draft: string }
export interface SqlTask { id: string; title: string; description: string; schema: string; starter: string; hint: string }
export interface LearningSnapshot { goals: LearningGoal[]; nodes: RouteNode[]; resources: LearningResource[]; tasks: SqlTask[] }
export interface LearningAdapter {
  readonly mode: 'mock'
  load(): Promise<LearningSnapshot>
  reply(text: string, signal: AbortSignal): Promise<string>
  runSql(taskId: string, sql: string): Promise<{ status: 'not-executed'; message: string }>
}
