/* Bridge: fetches images (with the extension's access) and hands them to the sandboxed model page. */
const frame = document.getElementById("model");
const waiting = new Map();
let seq = 0;
let ready = null;

function call(msg, transfer = []) {
  const id = ++seq;
  return new Promise((resolve) => {
    waiting.set(id, resolve);
    frame.contentWindow.postMessage({ ...msg, id }, "*", transfer);
  });
}

addEventListener("message", (e) => {
  if (e.source !== frame.contentWindow) return;
  if (e.data?.kind === "ready") return void boot();
  const done = waiting.get(e.data?.id);
  if (done) { waiting.delete(e.data.id); done(e.data); }
});

let bootResolve;
ready = new Promise((r) => (bootResolve = r));
async function boot() {
  const bytes = async (p) => new Uint8Array(await (await fetch(p)).arrayBuffer());
  const models = { nsfw: await bytes("models/nsfw.tflite"), objects: await bytes("models/objects.tflite") };
  const r = await call({ kind: "models", models }, [models.nsfw.buffer, models.objects.buffer]);
  bootResolve(r);
}

async function classify(src) {
  const r = await ready;
  if (r.error) return { error: r.error };
  const blob = await (await fetch(src)).blob();
  const bitmap = await createImageBitmap(blob);
  const res = await call({ kind: "classify", bitmap }, [bitmap]);
  return res.error ? { error: res.error } : res.result;
}

chrome.runtime.onMessage.addListener((msg, _sender, reply) => {
  if (msg.target !== "offscreen") return false;
  classify(msg.src).then(reply, (e) => reply({ error: String(e) }));
  return true;
});
