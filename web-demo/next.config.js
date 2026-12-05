/** @type {import('next').NextConfig} */
const nextConfig = {
  output: 'standalone',
  // Keep generated build artifacts out of the legacy tracked .next snapshot.
  distDir: '.next-runtime',
};
module.exports = nextConfig;
