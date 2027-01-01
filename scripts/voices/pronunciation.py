# Word -> phonemes, by reading real sentences with eSpeak and keeping each word's most common form.
import sys,re,collections,random,unicodedata,ctypes as c,multiprocessing as mp,time
sys.path.insert(0,"../site1");import espeakng_loader as l
E=None
def init(lang):
    global E;E=c.CDLL(l.get_library_path());E.espeak_Initialize(2,0,str(l.get_data_path()).encode(),0);E.espeak_TextToPhonemes.restype=c.c_char_p;E.espeak_SetVoiceByName(lang.encode())
def ph(t):
    b=c.c_char_p(t.encode());p=c.pointer(b);x=[]
    while p[0]: x.append((E.espeak_TextToPhonemes(c.cast(p,c.POINTER(c.c_void_p)),1,2) or b"").decode())
    return unicodedata.normalize("NFC",re.sub(r"\([^)]*\)",""," ".join(x)).replace("_","")).strip()
W=re.compile(r"[^\W\d_]+(?:['’\u200c-][^\W\d_]+)*|['’]n\b")
def parts(s): return [x for x in re.split(r"[.!?;:,()\"“”«»،؛؟–—]+|\s-\s",s) if x.strip() and not re.search(r"\d",x)]
def pair(s):
    o=[]
    for q in parts(s):
        w=W.findall(q);r=ph(" ".join(w)).split()
        if len(w)==len(r): o+=zip([x.lower().replace("’","'") for x in w],r)
    return o
def one(w): return w,ph(w).replace(" ","")
if __name__=="__main__":
    lang,src,out,N=sys.argv[1],sys.argv[2],sys.argv[3],int(sys.argv[4]);random.seed(1)
    S=open(src,encoding="utf8").read().split("\n");random.shuffle(S);test,tr=S[:3000],S[3000:3000+N]
    d=collections.defaultdict(collections.Counter);t0=time.time()
    with mp.Pool(12,init,(lang,)) as p:
        for o in p.imap_unordered(pair,tr,500):
            for a,b in o:d[a][b]+=1
        cnt=collections.Counter(w.lower().replace("’","'") for s in S for w in W.findall(s))
        extra=open(sys.argv[5],encoding="utf8").read().split("\n") if len(sys.argv)>5 else []
        keep=extra+[w for w,n in cnt.items() if n>=3 or w in d and n>=2]
        lex={w:d[w].most_common(1)[0][0] for w in keep if w in d and sum(d[w].values())>=3}
        for w,x in p.imap_unordered(one,[w for w in keep if w not in lex],500):
            if x: lex[w]=x
        ok=n=oov=0
        for o in p.imap(pair,test,100):
            for a,b in o:
                n+=1
                if a not in lex: oov+=1
                elif lex[a]==b: ok+=1
    open(out,"w",encoding="utf8").write("".join(f"{w}\t{x}\n" for w,x in sorted(lex.items())))
    print(lang,"entries",len(lex),"test words",n,"identical to eSpeak %.1f%%"%(100*ok/n),"unknown %.2f%%"%(100*oov/n),"secs",round(time.time()-t0))
