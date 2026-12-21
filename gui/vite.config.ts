import { defineConfig, type Plugin, type ProxyOptions } from "vite";
import react from "@vitejs/plugin-react-swc";
import tailwind from "tailwindcss";
import autoprefixer from "autoprefixer";
import fs from "node:fs";
import path from "node:path";

// The browser never sees the Management API key: the proxy adds it.
const FC_MANAGEMENT = process.env.FC_MANAGEMENT_URL ?? "http://127.0.0.1:8181";
const FC_MANAGEMENT_KEY = process.env.FC_MANAGEMENT_KEY ?? "change-me-management-key";
const AUTHORITY = process.env.AUTHORITY_URL ?? "http://127.0.0.1:1500";

// The catalog's own DID, left out of the participant list (scripts/fc-identity.sh writes it). The catalog serves it
// as /gui-config.json; in development this plugin does.
const identityFile = path.resolve(__dirname, "../.run/identity/did");
const FC_PARTICIPANT_ID =
  process.env.FC_PARTICIPANT_ID ??
  (fs.existsSync(identityFile) ? fs.readFileSync(identityFile, "utf8").trim() : "");

const guiConfig = (): Plugin => ({
  name: "gui-config",
  configureServer(server) {
    server.middlewares.use("/gui-config.json", (_req, res) => {
      res.setHeader("content-type", "application/json");
      res.end(JSON.stringify({ participantId: FC_PARTICIPANT_ID }));
    });
  },
  configurePreviewServer(server) {
    server.middlewares.use("/gui-config.json", (_req, res) => {
      res.setHeader("content-type", "application/json");
      res.end(JSON.stringify({ participantId: FC_PARTICIPANT_ID }));
    });
  },
});

const proxy: Record<string, ProxyOptions> = {
  "/fc": {
    target: FC_MANAGEMENT,
    changeOrigin: true,
    rewrite: (p) => p.replace(/^\/fc/, "/api/management"),
    headers: { "x-api-key": FC_MANAGEMENT_KEY },
  },
  "/authority": {
    target: AUTHORITY,
    changeOrigin: true,
    rewrite: (p) => p.replace(/^\/authority/, ""),
  },
};

export default defineConfig({
  plugins: [react(), guiConfig()],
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
