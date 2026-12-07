FROM node:25-alpine AS builder
WORKDIR /web
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.29-alpine
# Pull in patched Alpine packages: the base image tag lags behind security fixes (Trivy image scan, Q6).
RUN apk upgrade --no-cache
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY ak_proxy.conf /etc/nginx/ak_proxy.conf
COPY bff_proxy.conf /etc/nginx/bff_proxy.conf
COPY --from=builder /web/dist /usr/share/nginx/html
EXPOSE 80
