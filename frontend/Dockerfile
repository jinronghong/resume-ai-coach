FROM node:20-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:alpine
RUN printf '%s\n' \
    'server {' \
    '  listen 80;' \
    '  server_name _;' \
    '  root /usr/share/nginx/html;' \
    '  index index.html;' \
    '  client_max_body_size 10m;' \
    '  location / { try_files $uri $uri/ /index.html; }' \
    '  location /api/ {' \
    '    proxy_pass http://backend:8080;' \
    '    proxy_http_version 1.1;' \
    '    proxy_set_header Connection "";' \
    '    proxy_set_header Host $host;' \
    '    proxy_set_header X-Real-IP $remote_addr;' \
    '    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;' \
    '    proxy_buffering off;' \
    '    proxy_cache off;' \
    '    proxy_read_timeout 300s;' \
    '  }' \
    '}' > /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
