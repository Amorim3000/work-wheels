FROM node:22-alpine AS builder
WORKDIR /web
COPY package.json .
RUN npm install --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.29-alpine
COPY --from=builder /web/dist /usr/share/nginx/html
EXPOSE 80
