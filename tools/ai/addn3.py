# Adds a third look for nudity (the centre 85%), only where the first two looks were suspicious.
import json, os, glob, random
exec(open("score.py").read().split("out=[]")[0])
d=json.load(open("ai_scores.json"))
idx={(r["kind"],r["file"],r["variant"]):r for r in d}
rnd=random.Random(7); done=0
for kind in sorted(os.listdir("imgs")):
    label = "normal" if kind.startswith("normal") else kind
    for f in sorted(glob.glob(f"imgs/{kind}/*")):
        try: im=Image.open(f); im.load(); im=im.convert("RGB")
        except Exception: continue
        for v,whole,img in variants(im,rnd):
            r=idx.get((label,os.path.basename(f),v))
            if r is None: continue
            sus=min(r["n1"]["e"],r["n2"]["e"])>=0.3 or min(r["n1"]["s"]+r["n1"]["e"],r["n2"]["s"]+r["n2"]["e"])>=0.5
            if sus:
                w,h=img.size; c=img.crop((int(w*.075),int(h*.075),int(w*.925),int(h*.925)))
                r["n3"]=ns(c); done+=1
            else: r["n3"]=r["n2"]
json.dump(d,open("ai_scores.json","w"))
print("third looks:",done)
