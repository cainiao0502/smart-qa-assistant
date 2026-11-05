# ---- 构建阶段 ----
FROM node:20-alpine AS build
WORKDIR /app

COPY package.json package-lock.json* ./
# lockfile 已提交：用 npm ci 保证可复现构建；缺失时直接失败而不是悄悄漂移
RUN npm ci

COPY . .
RUN npm run build

# ---- 运行阶段：nginx 托管静态资源并反代 /api ----
FROM nginx:alpine
COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
