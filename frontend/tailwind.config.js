/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        canvas: '#F7F8FA',
        ink: '#182230',
        muted: '#5D6978',
        faint: '#8A94A2',
        line: '#E3E7ED',
        brand: {
          DEFAULT: '#1B5E47',
          hover: '#154B38',
          soft: '#ECF4F0',
          border: '#C4DDD2',
        },
      },
      fontFamily: {
        sans: [
          '"Inter"',
          '-apple-system',
          'BlinkMacSystemFont',
          '"PingFang SC"',
          '"Microsoft YaHei"',
          'sans-serif',
        ],
      },
    },
  },
  plugins: [],
};
