import json, os, sys, urllib.request, urllib.parse, concurrent.futures as cf
UA={"User-Agent":"VeilaTest/1.0 (classifier accuracy test)"}
import time
def get(url):
    for a in range(6):
        try:
            r=urllib.request.urlopen(urllib.request.Request(url,headers=UA),timeout=30).read(); time.sleep(0.4); return r
        except urllib.error.HTTPError as e:
            if e.code!=429: raise
            time.sleep(3*(a+1))
    raise Exception("429")
sets={
 "weapons":["Pistols","Assault rifles","Revolvers","Rifles","Glock pistols","AK-47","M16 rifle","Handguns","Shotguns","Sniper rifles","Submachine guns","Firearms in museums"],
 "alcohol":["Wine bottles","Beer bottles","Whisky bottles","Beer glasses"],
 "gambling":["Slot machines"],
 "normal_skip":["Dogs","Cats","Food","Landscapes","Football (soccer) players","Automobiles","Children playing","Birthday cakes","Classrooms","Bicycles","Kitchens","Playgrounds","Smartphones","Video game consoles","Beaches of Israel","Trees","Horses","Fruit","Toys","Musical instruments","Buses","Mountains","Flowers","Houses","Sports","Cartoon characters","Books","Computers","Streets","Parks"],
}
for kind,cats in sets.items():
    os.makedirs(f"imgs/{kind}",exist_ok=True)
    urls=[]
    for c in cats:
        q=urllib.parse.urlencode({"action":"query","generator":"categorymembers","gcmtitle":"Category:"+c,"gcmtype":"file","gcmlimit":"80","prop":"imageinfo","iiprop":"url|mime","iiurlwidth":"320","format":"json"})
        try:
            d=json.loads(get("https://commons.wikimedia.org/w/api.php?"+q))
            for p in d.get("query",{}).get("pages",{}).values():
                ii=p.get("imageinfo",[{}])[0]
                if ii.get("mime") in ("image/jpeg","image/png") and ii.get("thumburl"): urls.append(ii["thumburl"])
        except Exception as e: print("cat fail",c,e)
    print(kind,len(urls))
    def dl(i_u):
        i,u=i_u
        try:
            b=get(u); open(f"imgs/{kind}/{i}.jpg","wb").write(b); return 1
        except Exception: return 0
    with cf.ThreadPoolExecutor(2) as ex: print(kind,"ok",sum(ex.map(dl,enumerate(urls))))
