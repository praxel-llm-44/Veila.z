/*
 * Runs the two TFLite models from the Android app, in WebAssembly, fully on this computer.
 * Lives in a sandboxed page because the WebAssembly runtime needs code generation,
 * which normal extension pages do not allow. It talks only to offscreen.js.
 */
tflite.setWasmPath("lib/wasm/");
const log = (...a) => console.log("[veila-model]", ...a);
let modelBytes = null;

const SIZE = 224;
// The computer uses MobileNetV2 (the browser runtime cannot run V3); same ImageNet classes.
const WEAPONS = [413, 763, 764, 597, 471, 657, 744, 465, 847], UNIFORM = 652;
const ALCOHOL = [440, 441, 901, 907, 966, 503], SWIM = [445, 459, 638, 639, 842, 655], SLOT = 800;
let models = null;

async function load() {
  models ??= Promise.all([
    tflite.loadTFLiteModel(modelBytes.nsfw),
    tflite.loadTFLiteModel(modelBytes.objects),
  ]);
  return models;
}

const canvas = new OffscreenCanvas(SIZE, SIZE);
const ctx = canvas.getContext("2d", { willReadFrequently: true });

function pixels(bmp, crop) {
  ctx.clearRect(0, 0, SIZE, SIZE);
  const [sx, sy, sw, sh] = crop ?? [0, 0, bmp.width, bmp.height];
  ctx.drawImage(bmp, sx, sy, sw, sh, 0, 0, SIZE, SIZE);
  const d = ctx.getImageData(0, 0, SIZE, SIZE).data;
  const f = new Float32Array(SIZE * SIZE * 3);
  for (let i = 0, j = 0; i < d.length; i += 4) { f[j++] = d[i] / 255; f[j++] = d[i + 1] / 255; f[j++] = d[i + 2] / 255; }
  return tf.tensor4d(f, [1, SIZE, SIZE, 3]);
}

async function run(model, input) {
  const out = model.predict(input);
  const data = await out.data();
  out.dispose();
  return data;
}

async function classify(bmp) {
  const [nsfw, objects] = await load();
  const views = [null];
  if (bmp.width > 64 && bmp.height > 64 && Math.max(bmp.width, bmp.height) > 1.3 * Math.min(bmp.width, bmp.height)) {
    const s = Math.min(bmp.width, bmp.height);
    views.push([(bmp.width - s) / 2, (bmp.height - s) / 2, s, s]);
  }
  const x = pixels(bmp, null);
  const n = await run(nsfw, x);
  const result = { drawing: n[0], hentai: n[1], neutral: n[2], porn: n[3], sexy: n[4], weapons: 0, alcohol: 0, swimwear: 0, gambling: 0 };
  for (const v of views) {
    const input = v ? pixels(bmp, v) : x;
    const o = await run(objects, input);
    if (input !== x) input.dispose();
    const sum = (ids) => ids.reduce((a, i) => a + o[i], 0);
    result.weapons = Math.max(result.weapons, sum(WEAPONS) + 0.5 * o[UNIFORM]);
    result.alcohol = Math.max(result.alcohol, sum(ALCOHOL));
    result.swimwear = Math.max(result.swimwear, sum(SWIM));
    result.gambling = Math.max(result.gambling, o[SLOT]);
  }
  x.dispose();
  bmp.close();
  return result;
}


let queue = Promise.resolve();
addEventListener("message", (e) => {
  const { id, kind } = e.data || {};
  if (kind === "models") {
    modelBytes = e.data.models;
    log("loading models", modelBytes.nsfw.length, modelBytes.objects.length);
    load().then(() => { log("models ready"); parent.postMessage({ id, ok: true }, "*"); }, (err) => { log("model error", err); parent.postMessage({ id, error: String(err) }, "*"); });
    return;
  }
  if (kind !== "classify") return;
  queue = queue.then(() => classify(e.data.bitmap)
    .then((result) => parent.postMessage({ id, result }, "*"), (err) => parent.postMessage({ id, error: String(err) }, "*")));
});
parent.postMessage({ kind: "ready" }, "*");
