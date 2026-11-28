/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const backend = process.env.ARCHLENS_BACKEND_URL ?? 'http://localhost:8080'

// Extra hostnames the dev/preview server answers to (e.g. a domain in front of it):
// ARCHLENS_ALLOWED_HOSTS=c4.example.com,other.example.com  — or "true" to allow any host.
const allowedHostsEnv = process.env.ARCHLENS_ALLOWED_HOSTS?.trim()
const allowedHosts: true | string[] | undefined =
  allowedHostsEnv === 'true'
    ? true
    : allowedHostsEnv
      ? allowedHostsEnv.split(',').map((h) => h.trim()).filter(Boolean)
      : undefined

const proxy = {
  '/api': { target: backend, changeOrigin: true },
  '/actuator': { target: backend, changeOrigin: true },
}

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    allowedHosts,
    proxy,
  },
  preview: {
    port: 4173,
    allowedHosts,
    proxy,
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test-setup.ts'],
  },
})
