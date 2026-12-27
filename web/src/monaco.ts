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
    "editor.background": "#fffdf9",
    "editor.lineHighlightBackground": "#f6f1e8",
    "editorLineNumber.foreground": "#b3ada3",
  },
});

monaco.editor.defineTheme("looksfine-dark", {
  base: "vs-dark",
  inherit: true,
  rules: [],
  colors: {
    "editor.background": "#17171a",
    "editor.lineHighlightBackground": "#202024",
    "editorLineNumber.foreground": "#55545a",
  },
});

export { monaco };
