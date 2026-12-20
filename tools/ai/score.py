import os, sys, json, glob, random
import numpy as np
from PIL import Image
from ai_edge_litert.interpreter import Interpreter
A="/home/user/veila.z/android/app/src/main/assets/"
def load(p):
    it=Interpreter(model_path=A+p, num_threads=4); it.allocate_tensors(); return it
NS=load("nsfw.tflite"); OB=load("objects.tflite")
def run(it, img):
    x=np.asarray(img.convert("RGB").resize((224,224),Image.BILINEAR),dtype=np.float32)/255.
    i=it.get_input_details()[0]; it.set_tensor(i["index"],x[None]); it.invoke()
    return it.get_tensor(it.get_output_details()[0]["index"])[0]
W=[413,763,764,597,471,657,744,465,847]; U=652; AL=[440,441,901,907,966,503]; SW=[445,459,638,639,842,655]; SL=800
def grp(i):
    if i in W or i==U: return "weapons"
    if i in AL: return "alcohol"
    if i in SW: return "swimwear"
    if i==SL: return "gambling"
    return ""
def ns(img):
    n=run(NS,img); return dict(e=round(float(n[1]+n[3]),4), s=round(float(n[4]),4))
def ob(img):
    o=run(OB,img)
    return dict(w=round(float(o[W].sum()+0.5*o[U]),4), a=round(float(o[AL].sum()),4), sw=round(float(o[SW].sum()),4), g=round(float(o[SL]),4), top=grp(int(o.argmax())))
def scores(img, whole):
    d=dict(n1=ns(img), n2=ns(img.transpose(Image.FLIP_LEFT_RIGHT)), o1=ob(img))
    if whole:
        w,h=img.size; s=min(w,h); d["o2"]=ob(img.crop(((w-s)//2,(h-s)//2,(w-s)//2+s,(h-s)//2+s)))
    # compatibility with the summary below
    d.update(explicit=d["n1"]["e"], sexy=d["n1"]["s"], weapons=d["o1"]["w"], alcohol=d["o1"]["a"], swimwear=d["o1"]["sw"], gambling=d["o1"]["g"], top=d["o1"]["top"])
    return d
def variants(im, rnd):
    w,h=im.size
    yield "full", False, im
    s=min(w,h); yield "center", False, im.crop(((w-s)//2,(h-s)//2,(w-s)//2+s,(h-s)//2+s))
    import io
    b=io.BytesIO(); im.convert("RGB").save(b,"JPEG",quality=25); b.seek(0); yield "jpeg25", False, Image.open(b).convert("RGB")
    yield "dark", False, Image.eval(im.convert("RGB"), lambda v:int(v*0.6))
    # On a phone screen: a video/feed area inside a dark app frame (the whole-screen fallback).
    for k in range(2):
        scr=Image.new("RGB",(540,1200),(18,18,20) if k==0 else (245,245,245))
        tw=540; th=int(h*tw/w); th=min(th,700)
        scr.paste(im.convert("RGB").resize((tw,th)),(0,rnd.randint(120,400)))
        yield f"screen{k}", True, scr
    yield "small", False, im.resize((max(8,w//3),max(8,h//3))).resize((w,h))
out=[]; rnd=random.Random(7)
for kind in sorted(os.listdir("imgs")):
    label = "normal" if kind.startswith("normal") else kind
    for f in sorted(glob.glob(f"imgs/{kind}/*"))[:int(sys.argv[1]) if len(sys.argv)>1 else 10**9]:
        try: im=Image.open(f); im.load(); im=im.convert("RGB")
        except Exception: continue
        for v,whole,img in variants(im,rnd):
            d=scores(img,whole); d.update(kind=label,file=os.path.basename(f),variant=v,whole=whole); out.append(d)
json.dump(out,open("ai_scores.json","w"))
print(len(out))
import collections
for kind in sorted(set(d["kind"] for d in out)):
    rows=[d for d in out if d["kind"]==kind]
    for key in ["weapons","alcohol","explicit","sexy","swimwear"]:
        a=np.array([d[key] for d in rows]); print(kind,key,"p50=%.3f p90=%.3f p99=%.3f max=%.3f"%(np.percentile(a,50),np.percentile(a,90),np.percentile(a,99),a.max()))
    print(kind,"top",collections.Counter(d["top"] for d in rows).most_common())
