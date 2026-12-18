import make_icon as M
from PIL import Image

def arch(cx, ytop, halfw, ybase, p, n=160):
    pts=[]
    for i in range(n+1):
        t=-1+2*i/n
        x=cx+halfw*t
        y=ytop+(ybase-ytop)*(abs(t)**p)
        pts.append((x,y))
    return pts

def skew(x1,y1,ax,ay,x2,y2,n=160):
    """左缓右陡的单坡山"""
    pts=[]
    for i in range(n+1):
        t=i/n
        if t<=0.62:
            u=t/0.62
            pts.append((x1+(ax-x1)*u, y1+(ay-y1)*(u**1.25)))
        else:
            u=(t-0.62)/0.38
            pts.append((ax+(x2-ax)*u, ay+(y2-ay)*(u**0.75)))
    return pts

VARIANTS={
 "icon-v1.png": M.HILL,
 "icon-v2.png": arch(0.545,0.255,0.300,0.80,1.9),
 "icon-v3.png": skew(0.255,0.760,0.590,0.300,0.700,0.780),
}
out="/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
for name,pts in VARIANTS.items():
    M.HILL=pts
    M.build(True).resize((1536,1536), Image.LANCZOS).save(f"{out}/{name}")
    print("saved",name)
