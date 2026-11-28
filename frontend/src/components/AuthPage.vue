<script setup lang="ts">
import { ref } from 'vue'
import { AuthApiError, login, register, type AuthUser } from '../api/auth'

const props = defineProps<{ mode: 'login' | 'register'; notice?: string; serviceMessage?: string }>()
const emit = defineEmits<{
  navigate: [path: '/login' | '/register']
  authenticated: [user: AuthUser]
  registered: []
}>()

const username = ref('')
const displayName = ref('')
const password = ref('')
const confirmPassword = ref('')
const showPassword = ref(false)
const pending = ref(false)
const formError = ref('')
const fieldErrors = ref<Record<string, string>>({})

function resetError() {
  formError.value = ''
  fieldErrors.value = {}
}

function validationMessage(error: unknown) {
  if (error instanceof AuthApiError) {
    if (error.status === 429) return '尝试次数较多，请稍等片刻再试。'
    if (error.status === 503) return '账户服务暂时不可用，请稍后重试。'
    return error.message
  }
  return '暂时无法完成操作，请稍后重试。'
}

async function submit() {
  resetError()
  const cleanUsername = username.value.trim()
  const cleanDisplayName = displayName.value.trim()
  if (!cleanUsername) fieldErrors.value.username = '请输入用户名。'
  if (props.mode === 'register' && !cleanDisplayName) fieldErrors.value.displayName = '请输入显示名称。'
  if (password.value.length < 8) fieldErrors.value.password = '密码至少需要 8 个字符。'
  if (props.mode === 'register' && password.value !== confirmPassword.value) {
    fieldErrors.value.confirmPassword = '两次输入的密码不一致。'
  }
  if (Object.keys(fieldErrors.value).length) return

  pending.value = true
  try {
    if (props.mode === 'login') {
      const user = await login(cleanUsername, password.value)
      emit('authenticated', user)
      return
    }
    await register(cleanUsername, password.value, cleanDisplayName)
    username.value = ''
    displayName.value = ''
    password.value = ''
    confirmPassword.value = ''
    emit('registered')
  } catch (error) {
    if (error instanceof AuthApiError && error.details) {
      fieldErrors.value = { ...error.details }
      if (Object.keys(error.details).length) return
    }
    formError.value = validationMessage(error)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <main class="auth-screen">
    <section class="auth-story" aria-label="LearnWeave 学习平台介绍">
      <a class="auth-brand" href="/login" @click.prevent="emit('navigate', '/login')">
        <span class="brand-mark">▥</span><span>learnweave<span class="brand-dot">.</span></span>
      </a>
      <div class="story-copy">
        <span class="story-eyebrow"><i></i>LEARN AT YOUR OWN PACE</span>
        <h1>让每一次学习，<br>都知道下一步。</h1>
        <p>从一个目标开始，连接资料、路线与练习，慢慢建立真正属于你的理解。</p>
      </div>
      <div class="story-visual" aria-hidden="true">
        <div class="visual-orbit orbit-a"></div><div class="visual-orbit orbit-b"></div>
        <div class="visual-card"><span class="visual-label">YOUR LEARNING PATH</span><div class="visual-line"><i class="complete">✓</i><span>理解数据表</span><b></b></div><div class="visual-line"><i class="current">2</i><span>SELECT 与表达式</span><b></b></div><div class="visual-line"><i>3</i><span>WHERE 条件筛选</span></div><div class="visual-progress"><i></i></div><small>每一步，都算数。</small></div>
        <span class="visual-sparkle sparkle-one">✳</span><span class="visual-sparkle sparkle-two">✦</span>
      </div>
      <div class="story-foot"><span>为好奇心留一块地方。</span><span>学习是旅程，不是竞赛。</span></div>
    </section>

    <section class="auth-form-side">
      <div class="auth-form-wrap">
        <div class="mobile-brand"><span class="brand-mark">▥</span><strong>learnweave<span>.</span></strong></div>
        <span class="form-eyebrow">{{ mode === 'login' ? 'WELCOME BACK' : 'A GOOD PLACE TO BEGIN' }}</span>
        <h2>{{ mode === 'login' ? '欢迎回来' : '创建你的学习空间' }}</h2>
        <p class="form-intro">{{ mode === 'login' ? '登录后，接着完成你的下一步。' : '从一个目标开始，按自己的节奏持续学习。' }}</p>

        <div v-if="notice" class="auth-notice" role="status"><span>✓</span>{{ notice }}</div>
        <div v-if="serviceMessage" class="auth-notice service-notice" role="status">{{ serviceMessage }}</div>

        <form class="auth-form" @submit.prevent="submit" novalidate>
          <label v-if="mode === 'register'" class="auth-field" for="display-name">
            <span>显示名称 <b>*</b></span>
            <input id="display-name" v-model="displayName" name="displayName" type="text" autocomplete="name" maxlength="128" required placeholder="希望我们怎么称呼你" :aria-invalid="!!fieldErrors.displayName" :aria-describedby="fieldErrors.displayName ? 'display-name-error' : undefined" @input="resetError">
            <small v-if="fieldErrors.displayName" id="display-name-error" class="field-error">{{ fieldErrors.displayName }}</small>
          </label>

          <label class="auth-field" for="username">
            <span>用户名 <b>*</b></span>
            <input id="username" v-model="username" name="username" type="text" autocomplete="username" autocapitalize="none" autocorrect="off" spellcheck="false" maxlength="64" required placeholder="输入你的用户名" :aria-invalid="!!fieldErrors.username" :aria-describedby="fieldErrors.username ? 'username-error' : undefined" @input="resetError">
            <small v-if="fieldErrors.username" id="username-error" class="field-error">{{ fieldErrors.username }}</small>
          </label>

          <label class="auth-field" for="password">
            <span>密码 <b>*</b></span>
            <span class="password-control"><input id="password" v-model="password" name="password" :type="showPassword ? 'text' : 'password'" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" minlength="8" maxlength="72" required :placeholder="mode === 'login' ? '输入密码' : '至少 8 个字符'" :aria-invalid="!!fieldErrors.password" :aria-describedby="fieldErrors.password ? 'password-error' : (mode === 'register' ? 'password-hint' : undefined)" @input="resetError"><button type="button" :aria-label="showPassword ? '隐藏密码' : '显示密码'" @click="showPassword = !showPassword">{{ showPassword ? '隐藏' : '显示' }}</button></span>
            <small v-if="mode === 'register' && !fieldErrors.password" id="password-hint" class="field-hint">请设置至少 8 个字符的密码。</small>
            <small v-if="fieldErrors.password" id="password-error" class="field-error">{{ fieldErrors.password }}</small>
          </label>

          <label v-if="mode === 'register'" class="auth-field" for="confirm-password">
            <span>确认密码 <b>*</b></span>
            <input id="confirm-password" v-model="confirmPassword" name="confirmPassword" type="password" autocomplete="new-password" minlength="8" maxlength="72" required placeholder="再输入一次密码" :aria-invalid="!!fieldErrors.confirmPassword" :aria-describedby="fieldErrors.confirmPassword ? 'confirm-password-error' : undefined" @input="resetError">
            <small v-if="fieldErrors.confirmPassword" id="confirm-password-error" class="field-error">{{ fieldErrors.confirmPassword }}</small>
          </label>

          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
          <button class="auth-submit" type="submit" :disabled="pending"><span>{{ pending ? '请稍候…' : (mode === 'login' ? '登录' : '创建账户') }}</span><span aria-hidden="true">→</span></button>
        </form>

        <p class="auth-switch">{{ mode === 'login' ? '还没有账户？' : '已经有账户了？' }} <button type="button" @click="emit('navigate', mode === 'login' ? '/register' : '/login')">{{ mode === 'login' ? '创建账户' : '返回登录' }}</button></p>
        <p class="auth-privacy"><span>▤</span>你的学习空间由你掌控，个人资料默认私有。</p>
      </div>
      <footer class="auth-footer">© LearnWeave <span>学习，从下一步开始。</span></footer>
    </section>
  </main>
</template>

<style>
.auth-screen{min-height:100vh;display:grid;grid-template-columns:minmax(360px,.92fr) minmax(480px,1.08fr);background:#fbfcfa;color:#2b3d32}.auth-story{min-height:100vh;position:relative;overflow:hidden;padding:34px clamp(34px,6vw,90px);display:flex;flex-direction:column;background:#eef4ed}.auth-brand,.mobile-brand{display:flex;align-items:center;gap:10px;color:#2f4937;text-decoration:none;font-size:17px;font-weight:800;letter-spacing:-.5px}.brand-mark{width:29px;height:29px;display:grid;place-items:center;border:1px solid #5d8d67;border-radius:8px 8px 8px 3px;color:#588363;font-size:17px}.brand-dot,.mobile-brand strong span{color:#72a47b}.story-copy{position:relative;z-index:1;margin-top:clamp(74px,12vh,135px);max-width:420px}.story-eyebrow,.form-eyebrow{display:flex;align-items:center;gap:8px;color:#7b9580;letter-spacing:1.3px;font-size:9px;font-weight:700}.story-eyebrow i{width:6px;height:6px;border-radius:50%;background:#78a67e}.story-copy h1{font-size:clamp(30px,3.6vw,46px);letter-spacing:-1.8px;line-height:1.42;margin:20px 0 12px;color:#344c39}.story-copy p{max-width:350px;font-size:12px;color:#7c8f7e;line-height:2;margin:0}.story-visual{position:relative;height:310px;margin-top:26px;display:grid;place-items:center}.visual-orbit{position:absolute;width:330px;height:150px;border:1px solid #d7e5d6;border-radius:50%;transform:rotate(-22deg)}.orbit-b{width:360px;height:195px;transform:rotate(27deg);border-color:#dfeade}.visual-card{z-index:1;width:min(310px,82%);padding:20px 22px;background:#fff;border:1px solid #e2ebe0;border-radius:12px;box-shadow:0 15px 36px #36513b12;transform:rotate(-3deg)}.visual-label{font-size:8px;letter-spacing:1px;color:#9daa9b;font-weight:700}.visual-line{height:40px;display:flex;align-items:center;gap:10px;border-bottom:1px solid #f0f3ef;color:#718174;font-size:9px}.visual-line i{width:20px;height:20px;border:1px solid #e1e8e0;border-radius:50%;display:grid;place-items:center;color:#91a093;font-size:8px;font-style:normal}.visual-line i.complete{background:#659371;color:#fff;border-color:#659371}.visual-line i.current{border-color:#6f9b76;color:#5b8862;box-shadow:0 0 0 3px #edf4ed}.visual-line b{margin-left:auto;width:34px;height:4px;border-radius:6px;background:#edf2eb}.visual-progress{height:5px;border-radius:8px;background:#edf1ec;margin-top:15px;overflow:hidden}.visual-progress i{display:block;width:48%;height:100%;background:#78a47b}.visual-card>small{display:block;margin-top:9px;color:#9aa69a;font-size:8px}.visual-sparkle{position:absolute;color:#91af8f}.sparkle-one{right:17%;top:20%;font-size:21px}.sparkle-two{left:16%;bottom:16%;font-size:15px;color:#c7aa72}.story-foot{margin-top:auto;display:flex;justify-content:space-between;color:#8b9b8b;font-size:9px}.auth-form-side{position:relative;min-height:100vh;display:flex;align-items:center;justify-content:center;padding:48px 30px}.auth-form-wrap{width:min(390px,100%)}.mobile-brand{display:none}.form-eyebrow{font-size:8px;color:#829786}.auth-form-wrap h2{font-size:28px;letter-spacing:-.9px;color:#32473a;margin:10px 0 5px}.form-intro{font-size:11px;color:#909b91;margin:0 0 25px}.auth-form{display:grid;gap:16px}.auth-field{display:grid;gap:7px;color:#59695d;font-size:10px;font-weight:600}.auth-field>span:first-child b{color:#bd8069;font-size:9px}.auth-field input{width:100%;height:43px;padding:0 12px;border:1px solid #e1e7e0;border-radius:6px;background:#fff;outline:none;color:#3d4e41;font-size:10px;font-weight:400;transition:border-color .16s,box-shadow .16s}.auth-field input::placeholder{color:#b1bab1}.auth-field input:focus-visible{border-color:#77a17b;box-shadow:0 0 0 3px #edf4ed}.auth-field input[aria-invalid="true"]{border-color:#c77764}.password-control{position:relative;display:block}.password-control input{padding-right:60px}.password-control button{position:absolute;right:9px;top:50%;transform:translateY(-50%);border:0;background:transparent;color:#7e9481;font-size:8px;cursor:pointer}.field-hint,.field-error{font-size:8px;font-weight:400;line-height:1.5}.field-hint{color:#98a39a}.field-error,.form-error{color:#b15f4d}.form-error{padding:9px 11px;background:#fbf1ee;border:1px solid #f0dbd5;border-radius:6px;font-size:9px;line-height:1.6;margin:0}.auth-submit{height:43px;margin-top:2px;border:0;border-radius:6px;background:#568463;color:#fff;display:flex;justify-content:space-between;align-items:center;padding:0 14px;font-size:10px;cursor:pointer;transition:background .16s,transform .16s}.auth-submit:hover:not(:disabled){background:#426f4e;transform:translateY(-1px)}.auth-submit:focus-visible,.auth-switch button:focus-visible{outline:3px solid #b8d2b9;outline-offset:2px}.auth-submit:disabled{opacity:.65;cursor:wait}.auth-switch{text-align:center;color:#8c988e;font-size:9px;margin:18px 0 0}.auth-switch button{border:0;background:transparent;padding:4px;color:#527c5b;font-size:9px;font-weight:700;cursor:pointer}.auth-notice{display:flex;align-items:center;gap:8px;margin:-7px 0 17px;padding:10px 11px;border-radius:6px;background:#eff6ee;color:#5b805f;font-size:9px;line-height:1.5}.auth-notice>span{width:16px;height:16px;display:grid;place-items:center;border-radius:50%;background:#6e9a70;color:white;font-size:8px;flex:none}.service-notice{background:#f8f3e9;color:#8c7348}.auth-privacy{display:flex;justify-content:center;align-items:center;gap:6px;margin:26px 0 0;color:#a0aaa0;font-size:8px}.auth-privacy span{color:#84a184}.auth-footer{position:absolute;right:30px;bottom:20px;left:30px;display:flex;justify-content:space-between;color:#a3aca3;font-size:8px}.auth-footer span{color:#b0b8b0}
@media(max-width:900px){.auth-screen{grid-template-columns:minmax(290px,.8fr) minmax(390px,1.2fr)}.auth-story{padding:28px 34px}.story-copy h1{font-size:34px}.story-visual{height:260px}}
@media(max-width:680px){.auth-screen{display:block}.auth-story{display:none}.auth-form-side{min-height:100svh;padding:28px 23px 66px}.auth-form-wrap{max-width:390px}.mobile-brand{display:flex;margin:4px 0 54px;font-size:16px}.form-eyebrow{font-size:8px}.auth-form-wrap h2{font-size:25px}.form-intro{font-size:10px;margin-bottom:22px}.auth-footer{right:23px;left:23px}.auth-footer span{display:none}}
@media(prefers-reduced-motion:reduce){.auth-field input,.auth-submit{transition:none}}
</style>
