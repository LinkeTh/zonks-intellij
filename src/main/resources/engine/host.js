// Kotlin starts this host after the private page and its JCEF reply bridge are ready.
function startRenderer(reply) {
  const worker = new Worker("worker.js", { type: "module" });
  worker.onmessage = ({ data }) => reply(JSON.stringify(data));
  worker.onerror = event => reply(JSON.stringify({ type: "crash", message: event.message || "Worker crashed" }));
  window.renderDiagram = (id, source, options) => worker.postMessage({ id, source, options });
}
