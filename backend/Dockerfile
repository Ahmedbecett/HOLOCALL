# Debian/glibc is compatible with Prisma and the native argon2/sharp dependencies.
# Node 22 is required by firebase-admin >= 14.
FROM node:22-bookworm-slim AS build

WORKDIR /app
# openssl => libssl3 (Debian Bookworm = OpenSSL 3). Prisma detects libssl at
# GENERATE time to pick the query engine; python3 happens to pull libssl3, but
# we install openssl explicitly so detection is deterministic, not incidental.
RUN apt-get update && apt-get install -y --no-install-recommends python3 make g++ openssl \
    && rm -rf /var/lib/apt/lists/*

COPY package.json package-lock.json ./
RUN npm ci

COPY prisma ./prisma
RUN npx prisma generate

COPY . .
RUN npm run build

FROM node:22-bookworm-slim AS production
ENV NODE_ENV=production
WORKDIR /app

# Prisma re-detects libssl at RUNTIME to choose which query engine to load.
# node:22-bookworm-slim ships NO libssl (Node links OpenSSL statically into its
# own binary), so without this the detection fails ("Prisma failed to detect
# the libssl/openssl version"), the client falls back to debian-openssl-1.1.x,
# and boot crashes because only the debian-openssl-3.0.x engine was generated.
# Installing openssl (=> libssl3) makes runtime detection resolve to
# debian-openssl-3.0.x — matching the generated engine.
RUN apt-get update && apt-get install -y --no-install-recommends openssl \
    && rm -rf /var/lib/apt/lists/*

COPY package.json package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force

COPY --from=build /app/dist ./dist
COPY --from=build /app/prisma ./prisma
COPY --from=build /app/assets ./assets
COPY --from=build /app/node_modules/.prisma ./node_modules/.prisma

EXPOSE 10000
CMD ["node", "dist/main"]
