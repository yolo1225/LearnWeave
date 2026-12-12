<script setup lang="ts">
import FormField from '../components/ui/FormField.vue'
import Input from '../components/ui/Input.vue'
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '../api/client'
import { createCollection, listCollections } from '../api/content'
import type { Collection } from '../api/types'
import { ArrowRight, FolderOpen, LoaderCircle, Plus, RefreshCw, Search } from 'lucide-vue-next'

const router = useRouter()
const items = ref<Collection[]>([])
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
  <section class="page-content">
    <div class="page-heading"><div><h1>资料库</h1><p>管理你选择的学习资料与来源。</p></div><button class="secondary-button" :disabled="loading" @click="refresh"><RefreshCw :size="15" />刷新</button></div>
    <div class="toolbar-card"><form class="inline-create" @submit.prevent="addCollection"><FormField id="collection-name" v-slot="{ control }" label="新建集合" :error="formError"><Input v-bind="control" v-model="name" maxlength="100" placeholder="例如：MySQL 基础" required /></FormField><button class="primary-button" :disabled="saving || !name.trim()"><LoaderCircle v-if="saving" class="spin" :size="15" /><Plus v-else :size="16" />创建集合</button></form></div>
    <div v-if="error" class="notice notice-error page-notice"><span>{{ error }}</span><button class="text-button" @click="refresh">重试</button></div>
    <div v-else-if="loading" class="loading-panel"><LoaderCircle class="spin" :size="20" />正在读取你的资料集合</div>
    <div v-else-if="items.length === 0" class="empty-panel"><div class="empty-symbol"><FolderOpen :size="22" /></div><h2>还没有资料集合</h2><p>创建一个集合，再添加你想用于学习的资料。</p></div>
    <div v-else class="collection-grid"><RouterLink v-for="item in items" :key="item.collectionId" class="collection-card" :to="`/collections/${item.collectionId}`"><div class="collection-icon"><FolderOpen :size="19" /></div><div class="collection-card-copy"><h2>{{ item.name }}</h2><p>私人集合 · 创建于 {{ new Date(item.createdAt).toLocaleDateString() }}</p></div><ArrowRight :size="17" class="collection-arrow" /></RouterLink></div>
    <div class="feature-boundary"><span><Search :size="15" /></span><p>学习对话、目标、路线与练习可体验样例，尚未接入业务服务。</p><RouterLink to="/learn">进入学习空间</RouterLink></div>
  </section>
</template>
