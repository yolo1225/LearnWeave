<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ApiError } from '../api/client'
import { getPlatformConfig, savePlatformConfig, type PlatformConfig, type PdfProcessingLimits } from '../api/platformConfig'
import EmbeddingConfigPanel from './EmbeddingConfigPanel.vue'

const config = ref<PlatformConfig | null>(null)
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const notice = ref('')
const apiKey = ref('')
const reason = ref('')
const pdfEnabled = ref(false)
const pdfMiB = ref(50)
const textMiB = ref(20)
const topK = ref(5)
const modelVersion = ref('vlm')
const pdfLimits = ref<PdfProcessingLimits | null>(null)
const limitFields: { key: Exclude<keyof PdfProcessingLimits, 'maxInputBytes'>; label: string; unit: string; min: number; max: number }[] = [
  { key: 'maxPages', label: 'PDF 页数上限', unit: '页', min: 1, max: 200 },
  { key: 'supplierTimeoutSeconds', label: '供应商任务等待期限', unit: '秒', min: 30, max: 7200 },
  { key: 'maxArchiveBytes', label: '结果 ZIP 下载上限', unit: 'bytes', min: 1, max: 536870912 },
  { key: 'maxUncompressedBytes', label: 'ZIP 解压总量上限', unit: 'bytes', min: 1, max: 1073741824 },
  { key: 'maxArchiveEntries', label: 'ZIP 条目数上限', unit: '项', min: 1, max: 20000 },
  { key: 'maxJsonBytes', label: '结构 JSON 上限', unit: 'bytes', min: 1, max: 67108864 },
  { key: 'maxBlocks', label: '解析块数量上限', unit: '块', min: 1, max: 20000 },
  { key: 'maxTextCodePoints', label: '正文码点上限', unit: '码点', min: 1, max: 1000000 },
  { key: 'maxImages', label: '派生图片数量上限', unit: '张', min: 1, max: 1000 },
  { key: 'maxImageBytes', label: '单张图片字节上限', unit: 'bytes', min: 1, max: 20000000 },
  { key: 'maxImagePixels', label: '单张图片像素上限', unit: '像素', min: 1, max: 40000000 },
  { key: 'maxDerivedBytes', label: '单任务派生总量上限', unit: 'bytes', min: 1, max: 1000000000 },
  { key: 'maxTableRows', label: '单表行数上限', unit: '行', min: 1, max: 10000 },
  { key: 'maxTableColumns', label: '单表列数上限', unit: '列', min: 1, max: 1000 },
  { key: 'maxTableCells', label: '单表单元格上限', unit: '个', min: 1, max: 100000 },
]
// 前后端 PDF 任务、候选接收、私有派生资源和校对发布入口已接入；生产验收仍需真实服务联调。
const pdfProcessingReady = true
const canEnablePdf = computed(() => config.value?.mineruKeyConfigured || apiKey.value.trim().length > 0)

function apply(value: PlatformConfig) {
  config.value = value
  pdfEnabled.value = value.pdfEnabled
  pdfMiB.value = value.pdfMaxFileBytes / 1_048_576
  textMiB.value = value.textMaxFileBytes / 1_048_576
  topK.value = value.topK
  modelVersion.value = value.mineruModelVersion
  pdfLimits.value = { ...value.pdfLimits }
}

async function load() {
  loading.value = true
  error.value = ''
  try { apply(await getPlatformConfig()) }
  catch (cause) {
    error.value = cause instanceof ApiError && cause.status === 403
      ? '此页面仅管理员可访问。' : '配置暂时无法加载，请检查服务状态后重试。'
  } finally { loading.value = false }
}

async function save() {
  if (!config.value || !pdfLimits.value) return
  error.value = ''
  notice.value = ''
  if (pdfEnabled.value && !canEnablePdf.value) {
    error.value = '请在下方录入 MinerU API 密钥，再保存。Python 配置文件的 mineru.apiToken 仅供本地探针使用，不会自动导入平台。'
    document.getElementById('mineru-key')?.focus()
    return
  }
  if (!Number.isInteger(pdfMiB.value) || pdfMiB.value < 1 || pdfMiB.value > 190
    || !Number.isInteger(textMiB.value) || textMiB.value < 1 || textMiB.value > 20
    || !Number.isInteger(topK.value) || topK.value < 1 || topK.value > 20) {
    error.value = '请检查文件大小和召回条数范围。'
    return
  }
  if (limitFields.some(field => !Number.isSafeInteger(pdfLimits.value![field.key])
    || pdfLimits.value![field.key] < field.min || pdfLimits.value![field.key] > field.max)) {
    error.value = '请检查 PDF 资源限制，所有值须为范围内的整数。'
    return
  }
  saving.value = true
  try {
    const updated = await savePlatformConfig({
      expectedVersion: config.value.version,
      pdfEnabled: pdfEnabled.value,
      pdfMaxFileBytes: pdfMiB.value * 1_048_576,
      textMaxFileBytes: textMiB.value * 1_048_576,
      mineruModelVersion: modelVersion.value,
      topK: topK.value,
      mineruApiKey: apiKey.value.trim() || null,
      reason: reason.value.trim(),
      pdfLimits: { ...pdfLimits.value, maxInputBytes: pdfMiB.value * 1_048_576 },
    })
    apply(updated)
    apiKey.value = ''
    reason.value = ''
    notice.value = '平台配置已保存。密钥仅显示配置状态，不会回显。'
  } catch (cause) {
    if (cause instanceof ApiError && cause.status === 409) error.value = '配置版本已变化，当前草稿已保留；请刷新后核对最新值。'
    else error.value = cause instanceof ApiError ? cause.message : '配置保存失败，请稍后重试。'
  } finally { saving.value = false }
}

onMounted(() => { void load() })
</script>

<template>
  <section class="config-page" aria-labelledby="config-title">
    <header class="config-header"><div><span class="config-eyebrow">管理 / 运行参数</span><h1 id="config-title">平台配置</h1><p>在此管理 PDF 接入和资料检索使用的参数。配置版本 {{ config?.version ?? '—' }}</p></div><button type="button" class="config-refresh" :disabled="loading" @click="load">{{ loading ? '读取中…' : '刷新配置' }}</button></header>
    <p v-if="error" class="config-message is-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="config-message is-success" role="status">{{ notice }}</p>
    <div v-if="loading && !config" class="config-loading" role="status">正在读取服务端配置…</div>
    <form v-else-if="config" class="config-form" aria-labelledby="config-title" @submit.prevent="save">
      <fieldset :disabled="saving">
        <legend>PDF 文件解析</legend>
        <label class="config-check"><input v-model="pdfEnabled" type="checkbox" name="pdfEnabled"><span><strong>启用 PDF 上传与解析</strong><small>{{ pdfProcessingReady ? (canEnablePdf ? '勾选后点击保存配置生效；既有任务继续使用原配置快照。' : '可先勾选，保存前需录入下方 MinerU API 密钥。配置文件中的探针密钥不会自动导入。') : 'PDF 处理当前不可用。' }}</small></span></label>
        <label class="config-field" for="pdf-size"><span>PDF 单文件上限</span><span class="config-input-row"><input id="pdf-size" v-model.number="pdfMiB" name="pdfMaxMiB" type="number" min="1" max="190" step="1" required><span>MiB</span></span><small>支持 1–190 MiB；保守限制在供应商 200 MB 以内。</small></label>
        <label class="config-field" for="mineru-model"><span>MinerU 模型选项</span><input id="mineru-model" v-model="modelVersion" name="mineruModelVersion" type="text" maxlength="64" required autocomplete="off"><small>使用公共 API 支持的模型选项；当前默认 vlm。</small></label>
      <label class="config-field" for="mineru-key"><span>MinerU API 密钥</span><input id="mineru-key" v-model="apiKey" name="mineruApiKey" type="password" autocomplete="new-password" :placeholder="config.mineruKeyConfigured ? '已配置；填写新密钥可轮换' : '尚未配置'"><small>{{ config.mineruKeyConfigured ? '已配置。读取接口不会返回密钥明文。' : '未配置。密钥通过服务端加密保存。' }} 任务受理时按版本快照交给 Python worker。</small></label>
      </fieldset>
      <fieldset v-if="pdfLimits" :disabled="saving">
        <legend>PDF 处理资源限制</legend>
        <p class="config-check">这些限制随配置版本冻结，并在上传、任务执行和结果接收时校验。</p>
        <label v-for="field in limitFields" :key="field.key" class="config-field" :for="`pdf-limit-${field.key}`">
          <span>{{ field.label }}</span>
          <span class="config-input-row"><input :id="`pdf-limit-${field.key}`" v-model.number="pdfLimits[field.key]" :name="field.key" type="number" :min="field.min" :max="field.max" step="1" required><span>{{ field.unit }}</span></span>
          <small>允许范围 {{ field.min.toLocaleString() }}–{{ field.max.toLocaleString() }} {{ field.unit }}</small>
        </label>
      </fieldset>
      <fieldset :disabled="saving">
        <legend>上传与检索</legend>
        <label class="config-field" for="text-size"><span>TXT / Markdown 单文件上限</span><span class="config-input-row"><input id="text-size" v-model.number="textMiB" name="textMaxMiB" type="number" min="1" max="20" step="1" required><span>MiB</span></span><small>支持范围 1–20 MiB。</small></label>
        <label class="config-field" for="top-k"><span>检索召回 TopK</span><span class="config-input-row"><input id="top-k" v-model.number="topK" name="topK" type="number" min="1" max="20" step="1" required><span>条</span></span><small>这是检索返回候选条数，不会改变 OCR 任务。</small></label>
      </fieldset>
      <label class="config-field" for="config-reason"><span>本次调整说明</span><textarea id="config-reason" v-model="reason" name="reason" maxlength="500" rows="2" placeholder="例如：为扫描讲义启用 PDF 解析"></textarea></label>
      <div class="config-actions"><p>保存会创建新的配置版本。已受理任务继续使用其原配置快照。</p><button type="submit" class="config-save" :disabled="saving">{{ saving ? '保存中…' : '保存配置' }}</button></div>
    </form>
    <EmbeddingConfigPanel />
  </section>
</template>

<style scoped>
.config-page{max-width:1000px;margin:0 auto;padding:42px 46px 70px;color:#34483b}.config-header{display:flex;justify-content:space-between;align-items:flex-start;gap:20px;margin-bottom:24px}.config-eyebrow{color:#7a927e;font-size:12px}.config-header h1{margin:8px 0;font-size:28px}.config-header p,.config-actions p{margin:0;color:#87948a;font-size:13px}.config-refresh,.config-save{min-height:44px;border:1px solid #dce6dc;border-radius:9px;background:#fff;padding:0 16px;color:#526c57;font:inherit;cursor:pointer}.config-save{border-color:#4c8059;background:#4c8059;color:#fff}.config-refresh:disabled,.config-save:disabled{opacity:.55;cursor:wait}.config-form{display:grid;gap:18px}.config-form fieldset{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px 22px;border:1px solid #e5ebe3;border-radius:13px;background:#fff;padding:18px 20px 21px}.config-form legend{padding:0 8px;color:#47664e;font-size:15px;font-weight:700}.config-check{grid-column:1/-1;display:flex;gap:11px;align-items:center;padding:8px 0}.config-check input{width:20px;height:20px;accent-color:#4c8059}.config-check span,.config-field{display:grid;gap:7px}.config-check small,.config-field small{color:#87948a;font-size:12px;line-height:1.5}.config-field{color:#526357;font-size:13px}.config-field>input,.config-field textarea,.config-input-row input{width:100%;min-height:44px;border:1px solid #d8e1d8;border-radius:8px;background:#fff;padding:9px 11px;color:#35493a;font:inherit}.config-input-row{display:flex;align-items:center;gap:9px;max-width:260px}.config-input-row input{max-width:190px}.config-input-row>span{color:#87948a}.config-field input:focus-visible,.config-field textarea:focus-visible,.config-check input:focus-visible,.config-refresh:focus-visible,.config-save:focus-visible{outline:3px solid #84af8b;outline-offset:2px}.config-actions{display:flex;justify-content:space-between;align-items:center;gap:16px;padding:3px 2px}.config-message{border-radius:8px;padding:12px 14px;font-size:13px}.is-error{background:#fff2ef;color:#995b50}.is-success{background:#eff7ef;color:#4c7652}.config-loading{padding:32px;color:#77867a;text-align:center}@media(max-width:700px){.config-page{padding:28px 18px}.config-header{flex-direction:column}.config-form fieldset{grid-template-columns:1fr}.config-actions{align-items:stretch;flex-direction:column}.config-save{width:100%}}
</style>
