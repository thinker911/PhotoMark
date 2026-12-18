import make_icon as M
from PIL import Image

OUT="/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
# 定稿山形（v6）
cx, ytop, halfw, ybase, p = 0.545, 0.255, 0.300, 0.800, 1.9
xl, xr, n = 0.245, 0.672, 400
M.HILL = [(xl + (xr-xl)*i/n, ytop + (ybase-ytop)*(abs(((xl + (xr-xl)*i/n)-cx)/halfw)**p)) for i in range(n+1)]

big = M.build(True).resize((1536,1536), Image.LANCZOS)
big.save(f"{OUT}/icon-final.png")

import os
for s in (512,192,144,96,72,48):
    big.resize((s,s), Image.LANCZOS).save(f"{OUT}/ic_launcher_{s}.png")

# 自适应图标：背景纯色 + 前景（卡片图形，缩到安全区）
flat = Image.new("RGBA",(M.C,M.C),(0,0,0,0))
M.back_card(flat, int(M.C*0.560), int(M.C*0.430), (M.C*0.400, M.C*0.355))
M.front_card(flat, int(M.C*0.540), int(M.C*0.365), (M.C*0.544, M.C*0.586))
flat = flat.resize((1536,1536), Image.LANCZOS)
bbox = flat.getbbox()
fg = flat.crop(bbox)
target = int(432*0.60)
w,h = fg.size
sc = target/max(w,h)
fg = fg.resize((int(w*sc), int(h*sc)), Image.LANCZOS)
canvas = Image.new("RGBA",(432,432),(0,0,0,0))
canvas.alpha_composite(fg, ((432-fg.width)//2,(432-fg.height)//2))
canvas.save(f"{OUT}/ic_launcher_foreground.png")
Image.new("RGBA",(432,432),M.BG).save(f"{OUT}/ic_launcher_background.png")

# 单色（主题图标）：两块卡片的剪影
mono = Image.new("RGBA",(432,432),(0,0,0,0))
sil = Image.new("RGBA",(1536,1536),(0,0,0,0))
M.build_silhouette = None
print("ok", bbox)
