// Chromium can read back an SVG with HTML labels when the image is a self-contained data URL.
async function capturePng(source, surface) {
  const svg = new DOMParser().parseFromString(source, 'image/svg+xml').documentElement;
  if (!(svg instanceof SVGSVGElement)) throw new Error("Invalid SVG diagram");
  const box = svg.viewBox.baseVal;
  const w = box.width || svg.width.baseVal.value;
  const h = box.height || svg.height.baseVal.value;
  if (![w, h].every(value => Number.isFinite(value) && value > 0)) throw new Error("Invalid SVG dimensions");
  const scale = Math.min(2, 8192 / Math.max(w, h), Math.sqrt(16_000_000 / w / h));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.floor(w * scale));
  canvas.height = Math.max(1, Math.floor(h * scale));
  if (!box.width) svg.setAttribute('viewBox', `0 0 ${w} ${h}`);
  svg.setAttribute('width', canvas.width);
  svg.setAttribute('height', canvas.height);
  svg.style.maxWidth = 'none';
  const image = new Image();
  image.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(new XMLSerializer().serializeToString(svg));
  await image.decode();
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = surface;
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
  return canvas.toDataURL('image/png').split(',')[1];
}
