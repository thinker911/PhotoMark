#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""PhotoMark 图标：几何精确绘制，纯色平涂，无渐变 / 无阴影 / 无叠色。"""
import math
from PIL import Image, ImageDraw

BG    = (56, 198, 244, 255)   # #38C6F4 天青蓝
BACK  = (46, 147, 198, 255)   # #2E93C6 后层相册卡
WHITE = (255, 255, 255, 255)
DEEP  = (27, 127, 168, 255)   # #1B7FA8 深海蓝

CANVAS = 1536
S = 3
C = CANVAS * S
ANGLE = -10


def _hill_points():
    """V2 圆弧山（峰高、两侧圆），右端在 x=0.672 处收口，不越过两卡交汇点(0.688)"""
    cx, ytop, halfw, ybase, p = 0.545, 0.255, 0.300, 0.800, 1.9
    xl, xr = 0.245, 0.672
    n = 400
    pts = []
    for i in range(n + 1):
        x = xl + (xr - xl) * i / n
        y = ytop + (ybase - ytop) * (abs((x - cx) / halfw) ** p)
        pts.append((x, y))
    return pts


HILL = _hill_points()


def catmull_rom(pts, n=12):
    p = [pts[0]] + list(pts) + [pts[-1]]
    out = []
    for i in range(1, len(p) - 2):
        p0, p1, p2, p3 = p[i - 1], p[i], p[i + 1], p[i + 2]
        for j in range(n):
            t = j / n
            t2, t3 = t * t, t * t * t
            x = 0.5 * ((2 * p1[0]) + (-p0[0] + p2[0]) * t +
                       (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 +
                       (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3)
            y = 0.5 * ((2 * p1[1]) + (-p0[1] + p2[1]) * t +
                       (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 +
                       (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3)
            out.append((x, y))
    out.append(pts[-1])
    return out


def rot(pt, center, deg):
    a = math.radians(deg)
    dx, dy = pt[0] - center[0], pt[1] - center[1]
    return (center[0] + dx * math.cos(a) - dy * math.sin(a),
            center[1] + dx * math.sin(a) + dy * math.cos(a))


def front_left_polygon():
    """相机卡左侧轮廓（含圆角）拼成“卡片及其右侧”区域，用来裁掉山形的左侧溢出"""
    W, H = C * 0.540, C * 0.365
    rad = int(H * 0.17)
    cx, cy = C * 0.544, C * 0.586
    local = []
    for a in range(270, 179, -6):                 # 左上圆角：上沿 → 左沿
        t = math.radians(a)
        local.append((rad + rad * math.cos(t), rad + rad * math.sin(t)))
    for y in range(rad, int(H - rad) + 1, 8):     # 左沿
        local.append((0.0, y))
    for a in range(180, 89, -6):                  # 左下圆角：左沿 → 下沿
        t = math.radians(a)
        local.append((rad + rad * math.cos(t), H - rad + rad * math.sin(t)))
    out = []
    for x, y in local:
        out.append(rot((cx - W / 2 + x, cy - H / 2 + y), (cx, cy), ANGLE))
    out.append((C * 1.3, C * 1.3))
    out.append((C * 1.3, -C * 0.3))
    out.append((out[0][0], -C * 0.3))
    return out


def back_card(canvas, bw, bh, center):
    W, H = bw, bh
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    rad = int(H * 0.16)
    d.rounded_rectangle([0, 0, W - 1, H - 1], radius=rad, fill=BACK)
    rotl = layer.rotate(ANGLE, resample=Image.BICUBIC, expand=True)
    ox, oy = int(center[0] - rotl.width / 2), int(center[1] - rotl.height / 2)
    canvas.alpha_composite(rotl, (ox, oy))

    mask = Image.new("L", (C, C), 0)
    mask.paste(rotl.split()[3], (ox, oy))

    # 太阳（独立层，不参与裁切）
    sun_layer = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sun_layer)
    local_center = (W / 2, H / 2)
    sun = rot((W * 0.255, H * 0.295), local_center, ANGLE)
    sx, sy = ox + sun[0], oy + sun[1]
    r = W * 0.078
    sd.ellipse([sx - r, sy - r, sx + r, sy + r], fill=WHITE)

    # 山（独立层，裁掉相机卡左沿以左的部分）
    fg = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    fd = ImageDraw.Draw(fg)
    pts = [(x * C, y * C) for x, y in catmull_rom(HILL)]
    pts += [(pts[-1][0], C), (pts[0][0], C)]
    fd.polygon(pts, fill=WHITE)
    keep = Image.new("L", (C, C), 0)
    ImageDraw.Draw(keep).polygon(front_left_polygon(), fill=255)
    fg.putalpha(Image.composite(fg.split()[3], Image.new("L", (C, C), 0), keep))

    fg.putalpha(Image.composite(fg.split()[3], Image.new("L", (C, C), 0), keep))
    out = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    out.alpha_composite(sun_layer)
    out.alpha_composite(fg)
    out.putalpha(Image.composite(out.split()[3], Image.new("L", (C, C), 0), mask))
    canvas.alpha_composite(out)


def front_card(canvas, W, H, center):
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    b, rad = int(H * 0.030), int(H * 0.17)
    d.rounded_rectangle([0, 0, W - 1, H - 1], radius=rad, fill=DEEP)
    d.rounded_rectangle([b, b, W - 1 - b, H - 1 - b], radius=rad - b, fill=WHITE)

    lr = int(H * 0.262)
    lx, ly = int(W * 0.50), int(H * 0.395)
    d.ellipse([lx - lr, ly - lr, lx + lr, ly + lr], fill=DEEP)
    r1 = int(lr * 0.735)
    d.ellipse([lx - r1, ly - r1, lx + r1, ly + r1], outline=WHITE, width=int(H * 0.022))
    r2 = int(lr * 0.50)
    d.ellipse([lx - r2, ly - r2, lx + r2, ly + r2], fill=DEEP)

    th = int(H * 0.036)
    ay = int(H * 0.745)
    x1, x2 = int(W * 0.165), int(W * 0.835)
    hl, hw = int(H * 0.090), int(H * 0.070)
    d.rounded_rectangle([x1, ay - th // 2, x2, ay + th // 2], radius=th // 2, fill=DEEP)
    d.polygon([(x1 + hl, ay - hw), (x1 + hl, ay + hw), (x1, ay)], fill=DEEP)
    d.polygon([(x2 - hl, ay - hw), (x2 - hl, ay + hw), (x2, ay)], fill=DEEP)

    dy = int(H * 0.885)
    for cx, w in ((int(W * 0.385), int(W * 0.080)),
                  (int(W * 0.500), int(W * 0.048)),
                  (int(W * 0.615), int(W * 0.095))):
        d.rounded_rectangle([cx - w // 2, dy - th // 2, cx + w // 2, dy + th // 2],
                            radius=th // 2, fill=DEEP)

    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, W - 1, H - 1], radius=rad, fill=255)
    layer.putalpha(mask)
    rotl = layer.rotate(ANGLE, resample=Image.BICUBIC, expand=True)
    canvas.alpha_composite(rotl, (int(center[0] - rotl.width / 2), int(center[1] - rotl.height / 2)))


def build(squircle=True):
    canvas = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    bg = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    d = ImageDraw.Draw(bg)
    if squircle:
        d.rounded_rectangle([0, 0, C - 1, C - 1], radius=int(C * 0.2225), fill=BG)
    else:
        d.rectangle([0, 0, C - 1, C - 1], fill=BG)
    canvas.alpha_composite(bg)

    back_card(canvas, int(C * 0.560), int(C * 0.430), (C * 0.400, C * 0.355))
    front_card(canvas, int(C * 0.540), int(C * 0.365), (C * 0.544, C * 0.586))
    return canvas


if __name__ == "__main__":
    out = "/home/user/Doubao/chats/38461117453619202/PhotoMark/branding"
    build(True).resize((1536, 1536), Image.LANCZOS).save(f"{out}/icon-final.png")
    build(False).resize((1536, 1536), Image.LANCZOS).save(f"{out}/adaptive-foreground-1536.png")
    print("ok")
