<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { createCollection, listCollections } from '../api/content'
import type { Collection } from '../api/types'
import { ArrowRight, FolderOpen, LoaderCircle, Plus, RefreshCw, Search } from 'lucide-vue-next'

const router = useRouter()
const items = ref<Collection[]>([])
const query = ref('')
const filtered = computed(() => {
  const needle = query.value.trim().toLowerCase()
  return items.value.filter(item => item.name.toLowerCase().includes(needle))
})
const name = ref('')
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const formError = ref('')

async function refresh() {
  loading.value = true
  error.value = ''
  try { items.value = await listCollections() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : '资料集合暂时无法读取。'; if (cause instanceof ApiError && cause.status === 401) await router.replace('/login') }
  finally { loading.value = false }
}

async function addCollection() {
  if (!name.value.trim() || saving.value) return
  saving.value = true
  formError.value = ''
  try {
    const created = await createCollection(name.value.trim())
    name.value = ''
    await router.push(`/collections/${created.collectionId}`)
  } catch (cause) { formError.value = cause instanceof Error ? cause.message : '集合创建失败。' }
  finally { saving.value = false }
}

onMounted(refresh)
</script>

<template>
  <section class="page-content library-page">
    <div class="page-heading"><div><h1>资料库</h1><p>按学习主题整理文件，在集合中上传和检索资料。</p></div><button class="secondary-button" :disabled="loading" @click="refresh"><RefreshCw :size="15" />刷新</button></div>
    <div class="library-layout">
      <div class="toolbar-card"><FolderOpen aria-hidden="true" /><form class="inline-create" @submit.prevent="addCollection"><FormField id="collection-name" v-slot="{ control }" label="新建集合" :error="formError"><Input v-bind="control" v-model="name" maxlength="100" placeholder="例如：MySQL 基础" required /></FormField><button class="primary-button" :disabled="saving || !name.trim()"><LoaderCircle v-if="saving" class="spin" :size="15" /><Plus v-else :size="16" />创建集合</button></form><p>集合仅自己可见。创建后即可添加来源。</p></div>
      <div class="library-results">
        <div v-if="error" class="notice notice-error page-notice"><span>{{ error }}</span><button class="text-button" @click="refresh">重试</button></div>
        <div v-else-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取你的资料集合</div>
        <div v-else-if="items.length === 0" class="empty-panel"><div class="empty-symbol"><FolderOpen :size="22" /></div><h2>还没有资料集合</h2><p>创建一个集合，再添加你想用于学习的资料。</p></div>
        <template v-else>
          <div class="library-filter">
            <h2>我的集合 <span>{{ items.length }}</span></h2>
            <div><Search aria-hidden="true" /><Input v-model="query" type="search" aria-label="筛选集合" placeholder="按名称筛选集合" /></div>
          </div>
          <div v-if="!filtered.length" class="empty-panel"><h2>没有匹配的集合</h2><button class="secondary-button" @click="query = ''">清除筛选</button></div>
          <div class="collection-grid"><RouterLink v-for="item in filtered" :key="item.collectionId" class="collection-card" :to="`/collections/${item.collectionId}`"><div class="collection-icon"><FolderOpen :size="19" /></div><div class="collection-card-copy"><h2>{{ item.name }}</h2><p>私人集合 · 创建于 {{ new Date(item.createdAt).toLocaleDateString() }}</p></div><ArrowRight :size="17" class="collection-arrow" /></RouterLink></div>
        </template>
      </div>
    </div>
  </section>
</template>
