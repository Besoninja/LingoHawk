# Sentences and word counts from Wikipedia (Afrikaans).
import bz2,re,collections,sys,multiprocessing as mp,time
def clean(t):
    t=re.sub(r"(?s)\{\{[^{}]*\}\}|\{\|.*?\|\}|<ref.*?(?:</ref>|/>)|<!--.*?-->"," ",t);t=re.sub(r"(?s)\{\{[^{}]*\}\}"," ",t)
    t=re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]",r"\1",t);t=re.sub(r"<[^>]+>|\[http\S*|'{2,}|&\w+;"," ",t)
    o=[]
    for l in t.split("\n"):
        l=l.strip()
        if len(l)<40 or l[0] in "|!*#=:;{[": continue
        o+= [re.sub(r"\s+"," ",x) for x in re.split(r"(?<=[.!?])\s+(?=[A-Z'])",l) if 20<len(x)<220 and not re.search(r"[|{}\[\]=<>]",x)]
    return o
def texts():
    b=[];on=False;t0=time.time()
    for l in bz2.open("afwiki.bz2","rt",encoding="utf8"):
        if time.time()-t0>75: break
        if "<text" in l: on=True;l=l[l.index(">")+1:]
        if on:
            e="</text>" in l; b.append(l.split("</text>")[0])
            if e: yield "".join(b);b=[];on=False
if __name__=="__main__":
    n=0;c=collections.Counter()
    with mp.Pool(6) as p,open("af_sent.txt","w") as f:
        for o in p.imap_unordered(clean,texts(),64):
            for s in o:
                n+=1;f.write(s+"\n");c.update(re.findall(r"[^\W\d_]+(?:['’-][^\W\d_]+)*",s))
    print("sentences",n,"distinct",len(c),"seen 3+",sum(v>2 for v in c.values()))
