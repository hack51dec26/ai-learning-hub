import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const { KLX_API_PROXY_TARGET } = loadEnv(mode, '.', 'KLX_')
  const target = KLX_API_PROXY_TARGET?.trim() || 'http://127.0.0.1:8080'

  return {
    server: {
      proxy: {
        '^/api(?:/|\\?|$)': {
          target,
          changeOrigin: true,
        },
      },
    },
  }
})
