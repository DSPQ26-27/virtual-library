# syntax=docker/dockerfile:1
# Imagen del frontend: compila la web React con Vite y la sirve con Nginx, que además reenvía /api al gateway.
#   docker build -t biblioteca/frontend:local frontend

# Etapa 1: compilación (Node 24, la misma versión que el CI). Genera la carpeta dist/.
FROM node:24-alpine AS compilacion
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# Etapa 2: solo la web compilada, servida por Nginx sin usuario root (escucha en el 8080).
FROM nginxinc/nginx-unprivileged:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=compilacion /src/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=10s --retries=5 \
    CMD wget -q --spider http://127.0.0.1:8080/ || exit 1
