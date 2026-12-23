import { defineConfig, type ProxyOptions } from "vite";
import react from "@vitejs/plugin-react-swc";
import tailwind from "tailwindcss";
import autoprefixer from "autoprefixer";

// In development the console reads a running catalog's web console context (scripts/run.sh starts it on 8080).
const FC_GUI = process.env.FC_GUI_URL ?? "http://127.0.0.1:8080";
// The console's context path: EDC keys its servlet contexts by path, and the GNAP context holds `/`.
const BASE = "/console/";

const proxy: Record<string, ProxyOptions> = {
  [`${BASE}federation.json`]: { target: FC_GUI, changeOrigin: true },
  [`${BASE}gui-config.json`]: { target: FC_GUI, changeOrigin: true },
  [`${BASE}registry.json`]: { target: FC_GUI, changeOrigin: true },
  [`${BASE}grants.json`]: { target: FC_GUI, changeOrigin: true },
};

export default defineConfig({
  base: BASE,
  plugins: [react()],
  resolve: {
    dedupe: [
      "react",
      "react-dom",
      "react/jsx-runtime",
      "@tanstack/react-query",
      "@tanstack/react-router",
    ],
  },
  css: { postcss: { plugins: [tailwind, autoprefixer] } },
  // As in ds-protocol: @eunomia/ui stays out of the pre-bundle (its monaco chunk is lazy).
  optimizeDeps: {
    exclude: ["lucide-react", "@eunomia/ui"],
    include: [
      "react",
      "react/jsx-runtime",
      "react-dom",
      "react-dom/client",
      "@tanstack/react-query",
      "@tanstack/react-router",
      "@radix-ui/react-accordion",
      "@radix-ui/react-checkbox",
      "@radix-ui/react-dialog",
      "@radix-ui/react-dropdown-menu",
      "@radix-ui/react-icons",
      "@radix-ui/react-label",
      "@radix-ui/react-popover",
      "@radix-ui/react-select",
      "@radix-ui/react-separator",
      "@radix-ui/react-slot",
      "@radix-ui/react-tabs",
      "@radix-ui/react-tooltip",
      "class-variance-authority",
      "clsx",
      "cmdk",
      "dayjs",
      "dayjs/plugin/relativeTime",
      "motion/react",
      "react-hook-form",
      "react-syntax-highlighter",
      "react-syntax-highlighter/dist/esm/styles/hljs",
      "recharts",
      "sonner",
      "tailwind-merge",
      "vaul",
    ],
  },
  server: { port: 5180, strictPort: true, proxy },
  preview: { port: 5180, strictPort: true, proxy },
});
