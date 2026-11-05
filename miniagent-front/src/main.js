import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import { installGlobalErrorHandler } from './composables/useGlobalErrorHandler'
import './design/index.css'

const app = createApp(App)

app.use(router)
installGlobalErrorHandler(app)
app.mount('#app')
