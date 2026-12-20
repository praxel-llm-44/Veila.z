# Mirrors Verdicts.kt on the real model scores, to see what each setting would hide.
import json, sys, collections
T=dict(E=[0.45,0.60,0.80], S=[0.70,0.80,0.90], W=[0.30,0.40,0.55], A=[0.40,0.55,0.70], G=[0.45,0.60,0.75], SW=[0.45,0.60,0.75])
if len(sys.argv)>1: T.update(json.loads(sys.argv[1]))
WHOLE=0.10; NOTTOP=0.25; THREE=True
def bar(t,lv,whole): return min(t[lv]+(WHOLE if whole else 0),0.97)
def strong(sc,b): return sc>=b+(1-b)*0.55
BLURRY=8.0; BLUR_EXTRA=0.25
def nsfw(n,whole,lv,hides,sh=99):
    h=nsfw0(n,whole,lv,hides,sh)
    # A very blurry picture is never "sure": it can be blurred, not close the screen.
    return (h[0], h[1] and sh>=BLURRY) if h else None
def nsfw0(n,whole,lv,hides,sh=99):
    eb=min(bar(T["E"],lv,whole)+(BLUR_EXTRA if sh<BLURRY else 0),0.97)
    if "nudity" in hides and n["e"]>=eb: return ("nudity",strong(n["e"],eb))
    sb=min(bar(T["S"],lv,whole)+(BLUR_EXTRA if sh<BLURRY else 0),0.97); sug=n["s"]+n["e"]
    if sug>=sb and "sexual_suggestive" in hides: return ("sexual_suggestive",strong(sug,sb))
    return None
def objs(o,whole,lv,hides):
    for cat,grp,key,t in [("weapons","weapons","w","W"),("drugs_alcohol","alcohol","a","A"),("gambling","gambling","g","G"),("sexual_suggestive","swimwear","sw","SW")]:
        if cat not in hides: continue
        b=bar(T[t],lv,whole)
        if o["top"]!=grp: b=min(b+NOTTOP,0.97)
        if o[key]>=b: return (cat,strong(o[key],b))
    return None
def image(r,lv,hides):
    h=nsfw(r["n1"],r["whole"],lv,hides,r["sh"])
    if h:
        V=[r["n1"],r["n2"]]+([r["n3"]] if THREE else [])
        n={"e":min(x["e"] for x in V)}; n["s"]=min(x["s"]+x["e"] for x in V)-n["e"]
        h=nsfw(n,r["whole"],lv,hides,r["sh"])
        if h: return h
    h1=objs(r["o1"],r["whole"],lv,hides)
    if "o2" not in r: return h1
    h2=objs(r["o2"],r["whole"],lv,hides)
    # A whole screen: "sure" only when the full view and the centre agree.
    if h1 and h2 and h1[0]==h2[0]: return (h1[0], h1[1] and h2[1])
    h=h1 or h2
    return (h[0], False) if h else None
ALL={"nudity","sexual_suggestive","immodest_ads","weapons","drugs_alcohol","gambling"}
OWN={"weapons":"weapons","alcohol":"drugs_alcohol","gambling":"gambling"}
d=json.load(open("/tmp/claude-0/s/214586828787/scratchpad/ai_scores.json"))
for lv,name in enumerate(["strict","balanced","relaxed"]):
    fp=[r for r in d if r["kind"]=="normal" and image(r,lv,ALL)]
    print(f"{name}: normal hidden {len(fp)}/{sum(r['kind']=='normal' for r in d)}", collections.Counter((image(r,lv,ALL)[0],r['variant']) for r in fp).most_common(6))
    for k,c in OWN.items():
        rows=[r for r in d if r["kind"]==k]
        hit=[image(r,lv,{c}) for r in rows]; rec=sum(1 for h in hit if h)/max(1,len(rows))
        strongs=sum(1 for h in hit if h and h[1])/max(1,len(rows))
        wrong=[r for r in rows if image(r,lv,{"nudity"})]
        print(f"   {k}: found {rec:.0%} (sure {strongs:.0%}) of {len(rows)}; wrongly nudity {len(wrong)}")
