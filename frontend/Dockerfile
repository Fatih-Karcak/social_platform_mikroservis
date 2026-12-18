# syntax=docker/dockerfile:1.7
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# nginx, Alpine'in kendi paketinden: güvenlik yamaları Alpine deposuna resmi nginx imajlarından önce gelir
# (ör. nginx 1.30.7 / brotli 1.2.1 düzeltmeleri imaj yeniden derlenmeden önce yalnızca Alpine'de vardı).
# apk upgrade, taban imajdaki tüm paketleri derleme anındaki yamalı sürümlere çeker.
FROM alpine:3.24
RUN apk upgrade --no-cache \
 && apk add --no-cache nginx \
 && rm -f /etc/nginx/http.d/*.conf \
 && mkdir -p /usr/share/nginx/html
COPY nginx.main.conf /etc/nginx/nginx.conf
COPY nginx.conf /etc/nginx/http.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
# Alpine nginx paketinin oluşturduğu root olmayan kullanıcı; dosyalar root'a ait ve salt okunur kalır
USER nginx
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s CMD wget -qO- http://127.0.0.1:8080/healthz > /dev/null || exit 1
CMD ["nginx", "-g", "daemon off;"]
