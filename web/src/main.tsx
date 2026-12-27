import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./styles.css";
import "./monaco";
import { App } from "./App";
import { applyTheme, storedTheme } from "./theme";

applyTheme(storedTheme());

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
