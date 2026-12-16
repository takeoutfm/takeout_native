import "@fontsource/inter/400.css";
import "@fontsource/inter/600.css";
import "@fontsource/space-grotesk/500.css";
import "@fontsource/space-grotesk/700.css";
import "./styles.css";
import { render } from "preact";
import { App } from "./App";
import { listen } from "./keys";
import { registerKeys } from "./platform";
import { startReports } from "./report";
import { debugState } from "./focus";

if (import.meta.env.DEV) (window as unknown as { focusState: unknown }).focusState = debugState;

// The layout is drawn for the TV's 1920×1080; a smaller desktop window shows it scaled.
function fit() {
  const scale = window.innerWidth / 1920;
  (document.documentElement.style as unknown as { zoom: string }).zoom = scale === 1 ? "" : String(scale);
}
fit();
window.addEventListener("resize", fit);

startReports();
registerKeys();
listen();
render(<App />, document.getElementById("app")!);
