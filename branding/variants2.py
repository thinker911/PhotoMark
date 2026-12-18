import make_icon as M
from PIL import Image

def arc(cx, ytop, halfw, ybase, p, xl, xr, n=300):
    pts=[]
    for i in range(n+1):
        x = xl + (xr-xl)*i/n
        y = ytop + (ybase-ytop)*(abs((x-cx)/halfw)**p)
        pts.append((x,y))
    return pts

A = arc(0.505, 0.245, 0.190, 0.62, 1.75, 0.345, 0.665)     # 窄而高的圆弧山
B = arc(0.520, 0.275, 0.145, 0.55, 1.55, 0.395, 0.665)     # 小巧圆峰
C = [(0.330,0.470),(0.375,0.400),(0.420,0.352),(0.460,0.372),
     (0.500,0.318),(0.545,0.250),(0.585,0.300),(0.625,0.360),(0.665,0.410)]  # 双峰

out="/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
for name, pts in (("icon-a.png",A),("icon-b.png",B),("icon-c.png",C)):
    M.HILL = pts
    M.build(True).resize((1536,1536), Image.LANCZOS).save(f"{out}/{name}")
    print("ok", name)
