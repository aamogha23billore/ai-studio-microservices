import { defineConfig, transformWithEsbuild } from 'vite';
import react from '@vitejs/plugin-react';

// Preserve existing CRA .js files containing JSX during the migration.
const legacyJsx = {
  name: 'legacy-jsx',
  enforce: 'pre',
  async transform(code, id) {
    if (!/\/src\/.*\.js$/.test(id.replaceAll('\\', '/'))) return null;
    return transformWithEsbuild(code, id, { loader: 'jsx', jsx: 'automatic' });
  },
};
const proxy = Object.fromEntries(
  ['/api', '/ask-ai', '/recipe-creator', '/generate-image'].map(path => [
    path, { target: 'http://localhost:8095', changeOrigin: true }
  ])
);
export default defineConfig({
  plugins: [legacyJsx, react()],
  optimizeDeps: { esbuildOptions: { loader: { '.js': 'jsx' } } },
  server: { host: 'localhost', port: 3000, strictPort: true, proxy },
  preview: { host: 'localhost', port: 3000, strictPort: true, proxy },
});
