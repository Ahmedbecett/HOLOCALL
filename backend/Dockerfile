# Debian/glibc is compatible with Prisma and the native argon2/sharp dependencies.
# Node 22 is required by firebase-admin >= 14.
FROM node:22-bookworm-slim AS build

WORKDIR /app
# openssl => libssl3 (Debian Bookworm = OpenSSL 3). Prisma detects libssl at
# GENERATE time to pick the query engine; python3 happens to pull libssl3, but
# we install openssl explicitly so detection is deterministic, not incidental.
RUN apt-get update && apt-get install -y --no-install-recommends python3 make g++ openssl \
    && rm -rf /var/lib/apt/lists/*

# Copy dependency manifests and Prisma schema BEFORE npm ci
# so the postinstall "prisma generate" finds schema.prisma.
# Previous order (package.json -> npm ci -> prisma) caused:
#   Error: Could not find Prisma Schema that is required for this command.
COPY package.json package-lock.json ./
COPY prisma ./prisma
RUN npm ci

# Bust cache for new modules — force rebuild when source changes
ARG CACHE_BUST=20261206-1545
# Copy remaining source and build — ensure .dockerignore does not exclude dist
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

# Copy manifests and Prisma schema BEFORE npm ci --omit=dev
# to satisfy postinstall prisma generate in production stage.
COPY package.json package-lock.json ./
COPY prisma ./prisma
RUN npm ci --omit=dev && npm cache clean --force

COPY --from=build /app/dist ./dist
COPY --from=build /app/prisma ./prisma
COPY --from=build /app/assets ./assets
COPY --from=build /app/node_modules/.prisma ./node_modules/.prisma
COPY --from=build /app/node_modules/@prisma ./node_modules/@prisma
RUN echo "=== DIST ===" && ls -R dist | head -40 && ls -lh dist/src/main.js 2>&1 | head

EXPOSE 10000
CMD ["node", "dist/src/main.js"]
<<<<<<< HEAD
RUN echo "=== DIST ===" && ls -R dist | head -40 && echo "=== main check ===" && ls -lh dist/src/main.js dist/main.js 2>&1 | head

EXPOSE 10000
CMD ["node", "dist/src/main.js"]
=======
RUN ls -lh dist/ && ls -lh dist/*.js 2>&1 | head -20 || (echo "DIST MISSING" && ls -la)

EXPOSE 10000
CMD ["node", "dist/main.js"]
>>>>>>> origin/main
