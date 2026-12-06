/** @type {import('tailwindcss').Config} */
module.exports = {
  content: ['./src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        ink: { 950: '#070a12', 900: '#0b0e19', 850: '#0f1220', 800: '#131728', 750: '#181d33', 700: '#1e2438' },
        line: { DEFAULT: '#232a42', soft: '#1b2136' },
        violet: { 400: '#b3a2ff', 500: '#8f76ff', 600: '#7457f5' },
        ice: { 400: '#7fe4f5', 500: '#4fd2ea' },
        mint: { 400: '#5adfb5' },
        rose: { 400: '#ff7ab6' },
        dim: { 300: '#c6cadd', 400: '#9aa0b8', 500: '#767d97', 600: '#59607a' },
      },
      fontFamily: {
        sans: ['var(--font-body)', 'system-ui', 'sans-serif'],
        display: ['var(--font-display)', 'system-ui', 'sans-serif'],
      },
      boxShadow: {
        glow: '0 0 0 1px rgba(143,118,255,.25), 0 10px 40px rgba(116,87,245,.22)',
        panel: '0 18px 50px rgba(0,0,0,.45)',
      },
    },
  },
  plugins: [],
};
