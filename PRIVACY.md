# Privacy

zonks Mermaid does not collect, store or transmit personal data. It has no telemetry, no analytics, no accounts and
makes no network requests to the internet, except for the images your documents and diagrams name (see below).

What the plugin does with your data:

- **Rendering.** Diagrams are rendered on your computer by the WebAssembly engine bundled with the plugin. Diagram
  source never leaves the IDE.
- **Local asset server.** To feed the IDE's built-in browser (JCEF), the plugin serves its own bundled files (the engine
  and fonts) from a server bound to `127.0.0.1`. It is not reachable from other machines and serves nothing else.
- **Markdown preview.** Documents are rendered in memory. Local images are read from disk. Remote images with an `https` address
  are loaded from their server when the preview shows them, like in the IDE's own Markdown preview; `http` images are not loaded.
- **Diagram files.** The preview of a `.mmd` or `.mermaid` file loads the images a diagram names (flowchart image nodes) from
  their server when their address is `https`; `http` images are not loaded. Diagrams in the Markdown preview and PNG exports
  load none.
- **Links.** A web link in a preview opens in your default browser, and only when you click it.
- **PNG export.** Images are written only to the location you choose.
- **Settings.** Your rendering preferences (theme, hand-drawn style, background, layout width, timeout, limits) are
  stored by the IDE in `zonks.xml` in your IDE configuration folder.

The JetBrains Marketplace and your IDE handle downloads and updates of the plugin under
[JetBrains' privacy policy](https://www.jetbrains.com/legal/docs/privacy/privacy/); the plugin itself adds nothing to
that.

Questions: derzonk@outlook.com
