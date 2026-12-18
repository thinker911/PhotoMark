import make_icon as M
from PIL import Image

cx, ytop, halfw, ybase, p = 0.545, 0.255, 0.300, 0.800, 1.9
xl, xr, n = 0.245, 0.672, 400
M.HILL = [(xl + (xr-xl)*i/n, ytop + (ybase-ytop)*(abs(((xl + (xr-xl)*i/n)-cx)/halfw)**p)) for i in range(n+1)]

def make(name, bg, back, white, deep):
    M.BG, M.BACK, M.WHITE, M.DEEP = bg, back, white, deep
    M.build(True).resize((1536,1536), Image.LANCZOS).save(f"/home/user/Doubao/chats/38461117453619202/PhotoMark/branding/{name}")

# A 深底 + 白卡 + 天青描边
make("dark-a.png", (12,15,20,255), (27,127,168,255), (255,255,255,255), (56,198,244,255))
# B 深底 + 深卡 + 天青描边（更低亮）
make("dark-b.png", (12,15,20,255), (20,56,74,255), (20,45,58,255), (56,198,244,255))
print("ok")
