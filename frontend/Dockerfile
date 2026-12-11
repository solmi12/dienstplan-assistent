# Frontend image: the built Angular app, served by nginx on port 80.
# Stage 1 builds the app with Node, stage 2 only contains nginx + the built files (no Node, no sources).
# config.json in the image is the developer one; in production Caddy answers /config.json itself (deploy/Caddyfile).

FROM node:25-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npx ng build

FROM nginx:1.29-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/dienstplan-frontend/browser /usr/share/nginx/html
EXPOSE 80
