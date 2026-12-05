import init, { Renderer, looks, themes } from "./zonks_wasm.js";

async function fetchAsset(path) {
  const response = await fetch(path);
  if (!response.ok) throw new Error(`Cannot load ${path} (HTTP ${response.status})`);
  return response;
}

try {
  await init();
  const renderer = new Renderer();
  const fonts = await (await fetchAsset("fonts/fonts.json")).json();
  renderer.setFonts(await Promise.all(fonts.map(async ({ file }) =>
    new Uint8Array(await (await fetchAsset("fonts/" + file)).arrayBuffer())
  )));
  self.onmessage = ({ data: { id, source, options } }) => {
    try {
      const { theme, look, background, width, liftLimits } = options;
      const config = { theme, look };
      if (liftLimits) Object.assign(config, { maxTextSize: 100_000_000, maxEdges: 1_000_000 });
      const svg = renderer.render(source, JSON.stringify({ config, background, width, embedFonts: true }));
      if (new TextEncoder().encode(svg).length > 32 * 1024 * 1024) {
        self.postMessage({ type: "failed", id, message: "SVG exceeds the 32 MiB limit" });
      } else {
        self.postMessage({ type: "svg", id, svg });
      }
    } catch (error) {
      if (error.name === "zonksError" && error.detail) {
        const { message, location } = error.detail;
        self.postMessage({ type: "failed", id, message, location });
      } else {
        self.postMessage({ type: "crash", message: String(error) });
      }
    }
  };
  self.postMessage({ type: "ready", themes: themes(), looks: looks() });
} catch (error) {
  self.postMessage({ type: "crash", message: String(error) });
}
