import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    // host: true → 同时监听 IPv4(127.0.0.1)和 IPv6(::1),这样 localhost 和 127.0.0.1 都能访问
    host: true,
    port: 5173,
    open: false,
    proxy: {
      // 后端 Spring Boot 跑在 8080;前端所有 /api 请求都转发过去,避免跨域
      '/api': { target: 'http://127.0.0.1:8080', changeOrigin: true },
      // 报告文件 / 图片下载
      '/files': { target: 'http://127.0.0.1:8080', changeOrigin: true },
    },
  },
})
