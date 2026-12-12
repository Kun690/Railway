import './assets/main.scss'
import '@/request/axios'
import { createApp } from 'vue'
import { createPinia } from 'pinia'

import App from './App.vue'
import router from './router'
import { railwayMode } from './railwayMode'
import railMark from './assets/rail-mark.svg'

import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'

if (railwayMode) {
  document.title = '铁路施工现场协同管理系统'
  document.querySelector('link[rel="icon"]')?.setAttribute('href', railMark)
}

const app = createApp(App)

app.use(router)
app.use(ElementPlus)
app.use(createPinia())

app.mount('#app')

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}
