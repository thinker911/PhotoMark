from PIL import Image, ImageDraw
import numpy as np

SRC="/home/user/.doubao/agent_mode/workspace/.sessions/38461117453619202/attachments/attachment_1797592862_0"
OUT="/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
S=1536
a=np.asarray(Image.open(SRC).convert("RGB")).astype(int)

BG=(55,198,243); WHITE=(255,255,255); BACK=(46,146,199); DEEP=(27,128,169); BLACK=(0,0,0)

# 1) 去水印：右下角文字区域内的非底色像素填成底色（只在圆角内）
mask_wm=np.zeros(a.shape[:2],bool)
mask_wm[1400:1520, 1180:1520]=True
near_bg=(np.abs(a[:,:,0]-BG[0])<28)&(np.abs(a[:,:,1]-BG[1])<28)&(np.abs(a[:,:,2]-BG[2])<28)
a[mask_wm & ~near_bg]=BG

# 2) 调色板归类
def cls(px):
    d=[(np.sum((a-px)**2,axis=2),c) for c in (BG,WHITE,BACK,DEEP,BLACK)]
    ...
def classify():
    pal=np.array([BG,WHITE,BACK,DEEP,BLACK])
    flat=a.reshape(-1,3)
    idx=((flat[:,None,:]-pal[None,:,:])**2).sum(2).argmin(1)
    return idx.reshape(a.shape[:2])
lab=classify()

img=a.astype(np.uint8).copy()
img[lab==0]=BG; img[lab==1]=WHITE; img[lab==2]=BACK
img[lab==3]=DEEP; img[lab==4]=BLACK

# 3) 圆角遮罩
S4=S*2
m=Image.new("L",(S4,S4),0)
ImageDraw.Draw(m).rounded_rectangle([0,0,S4-1,S4-1],radius=int(S4*0.2225),fill=255)
m=m.resize((S,S),Image.LANCZOS)

Image.fromarray(img,"RGB").save(f"{OUT}/base_clean.png")
light=Image.fromarray(img,"RGB").convert("RGBA")
light.putalpha(m)
light.save(f"{OUT}/logo-light.png")

# 白底商店图
flat=Image.new("RGB",(S,S),(255,255,255)); flat.paste(light,(0,0),light)
flat.save(f"{OUT}/logo-light-white.png")

# 4) B2 深色重映射
dark=np.array(img)
out=dark.copy()
out[lab==0]=(12,15,20)      # 底
out[lab==2]=(30,86,112)     # 后卡
out[lab==1]=(15,30,38)      # 白：山/太阳/卡面 → 深
out[lab==3]=(56,198,244)    # 深蓝描边/镜头 → 天青
out[lab==4]=(56,198,244)    # 黑镜头/箭头 → 天青
dimg=Image.fromarray(out.astype(np.uint8),"RGB").convert("RGBA")
dimg.putalpha(m)
dimg.save(f"{OUT}/logo-dark-b2.png")
print("done")
