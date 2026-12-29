// Monaco is bundled with the app instead of loaded from a CDN, so everything works offline.
import * as monaco from "monaco-editor";
import EditorWorker from "monaco-editor/editor/editor.worker?worker";
import { loader } from "@monaco-editor/react";

self.MonacoEnvironment = {
  getWorker: () => new EditorWorker(),
};

loader.config({ monaco });

monaco.editor.defineTheme("looksfine-light", {
  base: "vs",
  inherit: true,
  rules: [],
  colors: {
    "editor.background": "#ffffff",
    "editor.lineHighlightBackground": "#f4f5f3",
    "editorLineNumber.foreground": "#8a929a",
  },
});

monaco.editor.defineTheme("looksfine-dark", {
  base: "vs-dark",
  inherit: true,
  rules: [],
  colors: {
    "editor.background": "#151a21",
    "editor.lineHighlightBackground": "#1b212a",
    "editorLineNumber.foreground": "#6d7782",
  },
});

export { monaco };
