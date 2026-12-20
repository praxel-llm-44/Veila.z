import json, os, glob, random, numpy as np
exec(open("score.py").read().split("out=[]")[0])
def sharp(img):
    g=np.asarray(img.convert("L").resize((224,224),Image.BILINEAR),dtype=np.float32)
    lap=np.abs(4*g[1:-1,1:-1]-g[:-2,1:-1]-g[2:,1:-1]-g[1:-1,:-2]-g[1:-1,2:])
    return round(float(lap.mean()),3)
d=json.load(open("ai_scores.json"))
idx={(r["kind"],r["file"],r["variant"]):r for r in d}
rnd=random.Random(7)
for kind in sorted(os.listdir("imgs")):
    label = "normal" if kind.startswith("normal") else kind
    for f in sorted(glob.glob(f"imgs/{kind}/*")):
        try: im=Image.open(f); im.load(); im=im.convert("RGB")
        except Exception: continue
        for v,whole,img in variants(im,rnd):
            r=idx.get((label,os.path.basename(f),v))
            if r is not None: r["sh"]=sharp(img)
for r in d: r.setdefault("sh", 10.0)
json.dump(d,open("ai_scores.json","w"))
sh=np.array([r["sh"] for r in d]); print(np.percentile(sh,[1,5,10,25,50]))
for v in ["full","small","center","screen0","jpeg25","dark"]:
    x=np.array([r["sh"] for r in d if r["variant"]==v]); print(v, np.percentile(x,[5,25,50,75]).round(2))
