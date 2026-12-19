import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';
const target = process.env.WORDFLOW_BACKEND || 'http://127.0.0.1:8001';
const headers = process.env.WORDFLOW_WEB_CLIENT_TOKEN ? {'X-Client-Token': process.env.WORDFLOW_WEB_CLIENT_TOKEN} : undefined;
const proxy = {'/api/v1':{ target, headers, changeOrigin: true }};
export default defineConfig({plugins:[vue()], server:{proxy}, preview:{proxy}});
