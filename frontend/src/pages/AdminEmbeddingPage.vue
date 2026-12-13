<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import PasswordInput from '../components/ui/PasswordInput.vue'
import Switch from '../components/ui/Switch.vue'
import { onMounted, reactive, ref } from 'vue'
import { getEmbeddingConfig, updateEmbeddingConfig } from '../api/admin'
import { AlertCircle, Check, LoaderCircle, RefreshCw, Save } from 'lucide-vue-next'

interface EmbeddingConfig { version: string; provider: string; baseUrl: string; model: string; dimensions: number; batchSize: number; maxInputTokens: number; externalProcessingAllowed: boolean; apiKeyConfigured: boolean; activeModel: string | null; activeDimensions: number | null; activeProfile: string | null; blockedReason: string | null; restartRequired: boolean }
const config = reactive<EmbeddingConfig>({ version: '', provider: '', baseUrl: '', model: '', dimensions: 0, batchSize: 1, maxInputTokens: 1, externalProcessingAllowed: false, apiKeyConfigured: false, activeModel: null, activeDimensions: null, activeProfile: null, blockedReason: null, restartRequired: false })
const apiKey = ref('')
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const success = ref('')

async function refresh() {
  loading.value = true; error.value = ''; success.value = ''
  try { Object.assign(config, await getEmbeddingConfig()) }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '向量配置读取失败。' }
  finally { loading.value = false }
}

async function save() {
  saving.value = true; error.value = ''; success.value = ''
  try {
    const result = await updateEmbeddingConfig({ expectedVersion: config.version, model: config.model, dimensions: config.dimensions, batchSize: config.batchSize, maxInputTokens: config.maxInputTokens, externalProcessingAllowed: config.externalProcessingAllowed, apiKey: apiKey.value })
    Object.assign(config, result); apiKey.value = ''; success.value = config.restartRequired ? '配置已保存；重启 AI 服务后生效。' : '配置已保存。'
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '向量配置保存失败。' }
  finally { saving.value = false }
}

onMounted(refresh)
</script>

<template>
  <section class="page-content embedding-page">
    <div class="page-heading"><div><h1>向量配置</h1><p>管理已配置的文本 Embedding 服务连接与执行参数。</p></div><button class="secondary-button" :disabled="loading" @click="refresh"><RefreshCw :size="15" />刷新</button></div>
    <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}</div><div v-if="success" class="notice page-notice" role="status"><Check :size="16" />{{ success }}</div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取向量配置</div>
    <template v-else-if="config.version">
      <form class="settings-panel embedding-form" @submit.prevent="save">
        <div class="settings-title"><span class="settings-icon"><Save :size="16" /></span><div><h2>文本向量模型</h2><p>模型和维度变更会形成新的索引 profile；此处不触发真实供应商调用。</p></div></div>
        <div class="config-fields two-columns"><FormField id="adminembeddingpage-field-1" v-slot="{ control }" label="供应商"><Input v-bind="control" class="form-control" :value="config.provider" disabled /></FormField><FormField id="adminembeddingpage-field-2" v-slot="{ control }" label="API 地址"><Input v-bind="control" class="form-control" :value="config.baseUrl" disabled /></FormField><FormField id="adminembeddingpage-field-3" v-slot="{ control }" label="模型名称"><Input v-bind="control" v-model="config.model" class="form-control" maxlength="128" pattern="[A-Za-z0-9._-]+" required /></FormField><FormField id="adminembeddingpage-field-4" v-slot="{ control }" label="向量维度"><Input v-bind="control" v-model.number="config.dimensions" class="form-control" type="number" min="1" max="4096" required /></FormField><FormField id="adminembeddingpage-field-5" v-slot="{ control }" label="批次大小"><Input v-bind="control" v-model.number="config.batchSize" class="form-control" type="number" min="1" max="10" required /></FormField><FormField id="adminembeddingpage-field-6" v-slot="{ control }" label="最大输入 Token"><Input v-bind="control" v-model.number="config.maxInputTokens" class="form-control" type="number" min="1" max="32768" required /></FormField></div>
        <fieldset class="provider-access">
          <legend>数据授权与密钥</legend><label class="toggle-row"><span><strong>允许外部处理</strong><small>允许向所配置的供应商发送必要的查询或资料片段。</small></span><Switch v-model="config.externalProcessingAllowed" /></label>
          <label class="secret-field" for="embedding-key">API Key <small>{{ config.apiKeyConfigured ? '已配置 · 留空保持原值' : '未配置' }}</small><PasswordInput id="embedding-key" v-model="apiKey" class="form-control" autocomplete="new-password" maxlength="2048" placeholder="输入新密钥以配置或轮换" /></label>
        </fieldset><h2>当前生效状态</h2><div class="active-model-state"><span class="state-dot" :class="config.blockedReason ? 'dot-amber' : 'dot-green'"></span><span>运行中：{{ config.activeModel || '未知' }}<template v-if="config.activeDimensions"> · {{ config.activeDimensions }} 维</template><template v-if="config.activeProfile"> · {{ config.activeProfile }}</template></span><small v-if="config.blockedReason">{{ config.blockedReason }}</small></div>
        <div v-if="config.restartRequired" class="notice"><AlertCircle :size="15" />配置文件已更新，AI 服务仍需重启后才会应用。</div>
        <div class="settings-submit"><span>修订 {{ config.version.slice(0, 12) }}… · 密钥不会回显</span><button class="primary-button" :disabled="saving"><LoaderCircle v-if="saving" class="spin" :size="15" /><Save v-else :size="15" />{{ saving ? '正在保存…' : '保存向量配置' }}</button></div>
      </form>
    </template>
    <div v-else class="empty-panel"><h2>向量配置未读取</h2><p>服务没有返回配置版本；不会使用本地模拟值。</p></div>
  </section>
</template>
