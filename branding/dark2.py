from PIL import Image
import numpy as np

SRC="/home/user/.doubao/agent_mode/workspace/.sessions/38461117453619202/attachments/attachment_1797592862_0"
OUT="/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
a=np.asarray(Image.open(SRC).convert("RGB")).astype(int)
BG=(55,198,243); WHITE=(255,255,255); BACK=(46,146,199); DEEP=(27,128,169); BLACK=(0,0,0)
pal=np.array([BG,WHITE,BACK,DEEP,BLACK])
lab=((a.reshape(-1,3)[:,None,:]-pal[None,:,:])**2).sum(2).argmin(1).reshape(a.shape[:2])

out=np.zeros_like(a)
out[lab==0]=(12,15,20)
out[lab==1]=(8,20,28)
out[lab==2]=(34,96,120)
out[lab==3]=(56,198,244)
out[lab==4]=(56,198,244)

# 镜头内的细白环 → 并入天青（避免深色细环）
deep=(lab==3)|(lab==4)
ring=np.zeros_like(deep)
for dy in range(-7,8):
    for dx in range(-7,8):
        ring |= np.roll(np.roll(deep,dy,0),dx,1)
fix=(lab==1)&ring
out[fix]=(56,198,244)

m=np.asarray(Image.open(f"{OUT}/logo-light.png").split()[3])
img=Image.fromarray(out.astype(np.uint8),"RGB").convert("RGBA")
img.putalpha(Image.fromarray(m))
img.save(f"{OUT}/logo-dark-b2.png")
img.resize((512,512),Image.LANCZOS).save(f"{OUT}/sm_dark.png")
print("ok")
