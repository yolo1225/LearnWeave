<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import PasswordInput from '../components/ui/PasswordInput.vue'
import Switch from '../components/ui/Switch.vue'
import { onMounted, ref } from 'vue'
import { getPlatformConfig, getPlatformHistory, updatePlatformConfig } from '../api/admin'
import type { PlatformSnapshot } from '../api/types'
import { AlertCircle, Check, Clock3, LoaderCircle, RefreshCw, Save, Shield } from 'lucide-vue-next'

const config = ref<PlatformSnapshot | null>(null)
const history = ref<PlatformSnapshot[]>([])
const apiKey = ref('')
const reason = ref('')
const busy = ref(false)
const loading = ref(true)
const error = ref('')
const success = ref('')

const fields = [
  ['maxInputBytes', '单文件输入字节', 1, 200_000_000], ['maxPages', '最大页数', 1, 200], ['maxArchiveBytes', '压缩包最大字节', 1, 536_870_912], ['maxUncompressedBytes', '解压后最大字节', 1, 1_073_741_824], ['maxArchiveEntries', '压缩包最大条目', 1, 20_000], ['maxJsonBytes', 'JSON 最大字节', 1, 67_108_864], ['maxBlocks', '最大解析块', 1, 20_000], ['maxTextCodePoints', '正文最大码点', 1, 1_000_000], ['maxImages', '最大图片数', 1, 1_000], ['maxImageBytes', '单图最大字节', 1, 20_000_000], ['maxImagePixels', '单图最大像素', 1, 40_000_000], ['maxDerivedBytes', '派生文件最大字节', 1, 1_000_000_000], ['maxTableRows', '表格最大行数', 1, 10_000], ['maxTableColumns', '表格最大列数', 1, 1_000], ['maxTableCells', '表格最大单元格', 1, 100_000], ['supplierTimeoutSeconds', '供应商超时秒数', 30, 7_200],
] as const

async function refresh() {
  loading.value = true; error.value = ''; success.value = ''
  try { const [snapshot, revisions] = await Promise.all([getPlatformConfig(), getPlatformHistory()]); config.value = snapshot; history.value = revisions }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '平台配置读取失败。' }
  finally { loading.value = false }
}

async function save() {
  if (!config.value || busy.value) return
  busy.value = true; error.value = ''; success.value = ''
  try {
    const result = await updatePlatformConfig({ expectedVersion: config.value.version, pdfEnabled: config.value.pdfEnabled, pdfMaxFileBytes: config.value.pdfMaxFileBytes, textMaxFileBytes: config.value.textMaxFileBytes, mineruModelVersion: config.value.mineruModelVersion, topK: config.value.topK, mineruApiKey: apiKey.value || null, reason: reason.value.trim(), pdfLimits: config.value.pdfLimits })
    config.value = result; apiKey.value = ''; reason.value = ''; success.value = '配置修订已保存。'
    history.value = await getPlatformHistory()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '配置保存失败。'; await refresh() }
  finally { busy.value = false }
}

onMounted(refresh)
function jump(index: number) {
  const target = document.querySelectorAll<HTMLElement>('.platform-layout .settings-panel')[index]
  target?.focus({ preventScroll: true })
  target?.scrollIntoView({ block: 'start' })
}
</script>

<template>
  <section class="page-content platform-page">
    <div class="page-heading"><div><h1>平台配置</h1><p>上传能力、PDF 处理限制与供应商密钥状态。</p></div><button class="secondary-button" :disabled="loading" @click="refresh"><RefreshCw :size="15" />刷新</button></div>
    <div v-if="error" class="notice notice-error page-notice" role="alert"><AlertCircle :size="16" />{{ error }}</div><div v-if="success" class="notice page-notice" role="status"><Check :size="16" />{{ success }}</div>
    <div v-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取平台配置</div>
    <template v-else-if="config">
      <div class="platform-layout">
        <nav class="config-nav" aria-label="配置分组">
          <button v-for="(title, index) in ['处理能力', '资源限制', '保存配置', '近期修订']" :key="title" @click="jump(index)">{{ title }}</button>
        </nav>
        <div>
          <form class="admin-config-form" @submit.prevent="save">
            <section tabindex="-1" class="settings-panel"><div class="settings-title"><span class="settings-icon"><Shield :size="17" /></span><div><h2>PDF 处理能力</h2><p>只有密钥已配置并启用时，用户才会获得 PDF 上传入口。</p></div><span class="version-mark">修订 {{ config.version }}</span></div><label class="toggle-row"><span><strong>允许 PDF 导入</strong><small>影响新上传；既有任务使用其受理时的配置快照。</small></span><Switch v-model="config.pdfEnabled" /></label><div class="config-fields two-columns"><FormField id="adminplatformpage-field-1" v-slot="{ control }" label="PDF 上传上限（字节）"><Input v-bind="control" v-model.number="config.pdfMaxFileBytes" class="form-control" type="number" min="1048576" max="200000000" required /></FormField><FormField id="adminplatformpage-field-2" v-slot="{ control }" label="文本上传上限（字节）"><Input v-bind="control" v-model.number="config.textMaxFileBytes" class="form-control" type="number" min="1" max="20971520" required /></FormField><FormField id="adminplatformpage-field-3" v-slot="{ control }" label="MinerU 模型版本"><Input v-bind="control" v-model="config.mineruModelVersion" class="form-control" maxlength="64" pattern="[A-Za-z0-9._-]{1,64}" required /></FormField><FormField id="adminplatformpage-field-4" v-slot="{ control }" label="向量检索召回 TopK"><Input v-bind="control" v-model.number="config.topK" class="form-control" type="number" min="1" max="20" required /></FormField></div><div class="secret-field"><label for="mineru-key">MinerU API Key <small>{{ config.mineruKeyConfigured ? '已配置 · 输入新值可轮换' : '未配置' }}</small></label><PasswordInput id="mineru-key" v-model="apiKey" class="form-control" autocomplete="new-password" maxlength="2048" placeholder="留空则沿用已保存密钥" /></div></section>
            <section tabindex="-1" class="settings-panel"><div class="settings-title"><span class="settings-icon"><Clock3 :size="17" /></span><div><h2>PDF 处理资源限制</h2><p>以下值会随新任务冻结；文本上传限制与 PDF 输入限制分别管理。</p></div></div><div class="config-fields two-columns limits-grid"><FormField v-for="[key, label, min, max] in fields" :id="`pdf-limit-${key}`" :key="key" v-slot="{ control }" :label="label"><Input v-bind="control" v-model.number="config.pdfLimits[key]" class="form-control" type="number" :min="min" :max="max" required /></FormField></div></section>
            <section tabindex="-1" class="settings-panel"><FormField id="adminplatformpage-field-5" v-slot="{ control }" label="修订原因"><Input v-bind="control" v-model="reason" class="form-control" maxlength="500" placeholder="说明本次配置调整用途" /></FormField><div class="settings-submit"><span>密钥不会回显；清除密钥需由服务端配置流程执行。</span><button class="primary-button" :disabled="busy"><LoaderCircle v-if="busy" class="spin" :size="15" /><Save v-else :size="15" />{{ busy ? '正在保存…' : '保存配置修订' }}</button></div></section>
          </form>
          <section tabindex="-1" class="settings-panel revision-panel"><div class="settings-title"><span class="settings-icon"><Clock3 :size="17" /></span><div><h2>近期修订</h2><p>配置快照由服务返回。</p></div></div><div v-if="history.length" class="revision-list"><div v-for="item in history" :key="item.version" class="revision-row"><strong>修订 {{ item.version }}</strong><span>PDF {{ item.pdfEnabled ? '启用' : '停用' }} · TopK {{ item.topK }}</span><small>{{ item.mineruKeyConfigured ? '供应商密钥已配置' : '供应商密钥未配置' }}</small></div></div><div v-else class="empty-inline">没有历史修订。</div></section>
        </div>
      </div>
    </template>
  </section>
</template>
