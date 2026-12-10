# miniagent-front

ragent 的前端：Vue 3 + Vite，自研 UI 组件（`src/ui`），Markdown 用 marked + highlight.js + DOMPurify 渲染，PDF 预览用 pdfjs-dist。

## 环境要求

- Node.js 22.22.2+ 或 24.15+（CI 与 Docker 使用 Node 24）

## 开发

```sh
npm ci
npm run dev
```

开发服务器默认把 `/api` 代理到 `http://127.0.0.1:8080`；后端在别处时：

```sh
VITE_API_TARGET=http://127.0.0.1:8080 npm run dev
```

## 构建

```sh
npm run build   # 产物在 dist/
```

## 测试

```sh
npm run test:unit        # Vitest 单测（tests/unit）
npm run test:e2e:install # 首次：安装 Playwright Chromium
npm run test:e2e        # Playwright e2e（tests/e2e，自带 mock server）
npm run lint
```

## 目录

- `src/views`：页面（聊天、文档、知识库、MCP、Skill、管理端、设置、登录）
- `src/components`：业务组件；`src/ui`：通用 UI 原语
- `src/composables`：会话、流式、Markdown、主题等组合逻辑
- `src/api`：HTTP 与 SSE 客户端
- `tests/unit`、`tests/e2e`：单测与端到端测试
