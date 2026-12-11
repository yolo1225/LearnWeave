<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ApiError } from '../api/client'
import { getEmbeddingConfig, saveEmbeddingConfig, type EmbeddingConfig } from '../api/platformConfig'

const config = ref<EmbeddingConfig | null>(null)
const apiKey = ref('')
const busy = ref(false)
const error = ref('')
const notice = ref('')
async function load() {
  busy.value = true
  error.value = ''
  try { config.value = await getEmbeddingConfig() }
  catch (cause) { error.value = cause instanceof ApiError ? cause.message : '向量配置读取失败，请检查 AI 服务并重试。' }
  finally { busy.value = false }
}
async function save() {
  if (!config.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    config.value = await saveEmbeddingConfig(config.value, apiKey.value)
    apiKey.value = ''
    notice.value = config.value.restartRequired ? '已保存。请重启 AI 服务，再刷新此处确认生效。' : '已保存，与当前运行配置一致。'
  } catch (cause) {
    error.value = cause instanceof ApiError && cause.status === 409
      ? '配置已被修改，草稿已保留；请刷新后重新核对。'
      : cause instanceof ApiError ? cause.message : '向量配置保存失败，请稍后重试。'
  } finally { busy.value = false }
}
onMounted(() => { void load() })
</script>

<template>
  <section class="embedding-panel" aria-labelledby="embedding-heading">
    <h2 id="embedding-heading">文本向量模型</h2>
    <p>阿里云文本向量服务。保存到受保护的 AI 服务配置文件，重启 AI 服务后生效。</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="notice" role="status">{{ notice }}</p>
    <button type="button" :disabled="busy" @click="load">{{ busy ? '处理中…' : '刷新向量配置' }}</button>
    <form v-if="config" aria-labelledby="embedding-heading" @submit.prevent="save">
      <p>当前运行：{{ config.activeModel || '未配置' }} / {{ config.activeDimensions }} 维；{{ config.blockedReason ? `不可用：${config.blockedReason}` : '配置齐备，尚不代表供应商调用验证通过' }}</p>
      <p v-if="config.restartRequired" role="status">已保存的参数与运行配置不同，等待重启 AI 服务。</p>
      <p>服务地址：{{ config.baseUrl }}</p>
      <fieldset :disabled="busy">
        <legend>下次启动使用的参数</legend>
        <label for="embedding-model">模型名称<input id="embedding-model" v-model="config.model" name="model" required maxlength="128" pattern="[a-zA-Z0-9._\-]+" autocomplete="off"></label>
        <label for="embedding-dimensions">向量维度<input id="embedding-dimensions" v-model.number="config.dimensions" name="dimensions" type="number" min="1" max="4096" required></label>
        <label for="embedding-batch">每批文本条数<input id="embedding-batch" v-model.number="config.batchSize" name="batchSize" type="number" min="1" max="10" required></label>
        <label for="embedding-tokens">单条输入 Token 上限<input id="embedding-tokens" v-model.number="config.maxInputTokens" name="maxInputTokens" type="number" min="1" max="32768" required></label>
        <label for="embedding-key">向量 API 密钥<input id="embedding-key" v-model="apiKey" name="apiKey" type="password" maxlength="2048" autocomplete="new-password" :placeholder="config.apiKeyConfigured ? '已配置；留空沿用' : '未配置'"><small>读取接口不返回密钥；此密钥与 MinerU 密钥分别管理。</small></label>
        <label class="consent"><input v-model="config.externalProcessingAllowed" name="externalProcessingAllowed" type="checkbox">允许将资料文本发送至阿里云生成向量</label>
      </fieldset>
      <p>模型、维度或向量空间改变后需重新建立索引；已有索引不会自动转换。保存不会发起付费验证调用。</p>
      <button type="submit" :disabled="busy">{{ busy ? '保存中…' : '保存向量配置' }}</button>
    </form>
  </section>
</template>

<style scoped>
.embedding-panel{margin-top:28px;padding:22px;border:1px solid #d8e1d8;border-radius:12px;background:#fff}.embedding-panel h2{font-size:20px}.embedding-panel p{font-size:13px;line-height:1.7}.embedding-panel form{display:grid;gap:12px}.embedding-panel fieldset{display:grid;gap:16px;border:1px solid #d8e1d8;padding:18px}.embedding-panel label{display:grid;gap:8px}.embedding-panel input:not([type=checkbox]){min-height:44px;padding:8px;border:1px solid #767676;border-radius:6px;font:inherit}.embedding-panel .consent{display:flex;align-items:center;gap:10px}.embedding-panel button{min-height:44px;padding:8px 16px;border:1px solid #557c5c;border-radius:6px;background:#f3f7f1;color:#34483b;cursor:pointer}.embedding-panel :focus-visible{outline:2px solid #426c50;outline-offset:3px}.embedding-panel [role=alert]{color:#a32b25}
</style>
