import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// In development the API runs separately; in production the platform serves this build itself.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: { "/api": "http://localhost:8080" },
  },
  build: {
    outDir: "dist",
    chunkSizeWarningLimit: 4000,
  },
});
