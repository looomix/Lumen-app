#!/usr/bin/env python3
"""生成 Lumen 品牌资源：自适应图标、README 横幅与界面预览。
用法：python tools/generate_assets.py
"""
from pathlib import Path
import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
ASSETS = ROOT / "assets"
ASSETS.mkdir(exist_ok=True)

C1 = (108, 140, 255)
C2 = (139, 92, 246)
C3 = (34, 211, 238)
BG = (7, 11, 20)
TEXT = (243, 246, 255)
SUB = (150, 163, 188)


def font(size, bold=False):
    candidates = [
        "C:/Windows/Fonts/msyhbd.ttc" if bold else "C:/Windows/Fonts/msyh.ttc",
        "C:/Windows/Fonts/segoeuib.ttf" if bold else "C:/Windows/Fonts/segoeui.ttf",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    ]
    for p in candidates:
        if Path(p).exists():
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def gradient(size, stops, diagonal=True):
    w, h = size
    img = Image.new("RGB", size)
    px = img.load()
    for y in range(h):
        for x in range(w):
            t = ((x / max(1, w - 1)) + (y / max(1, h - 1))) / 2 if diagonal else y / max(1, h - 1)
            seg = t * (len(stops) - 1)
            i = min(int(seg), len(stops) - 2)
            px[x, y] = mix(stops[i], stops[i + 1], seg - i)
    return img


def aurora(img, blobs, alpha_scale=1.0):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    w, h = img.size
    for cx, cy, radius, color, strength in blobs:
        cx, cy = cx * w, cy * h
        for i in range(46, 0, -1):
            r = radius * i / 46
            a = int(strength * alpha_scale * (1 - i / 46) ** 1.6)
            d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(*color, max(0, a)))
    layer = layer.filter(ImageFilter.GaussianBlur(radius=max(6, w // 90)))
    return Image.alpha_composite(img.convert("RGBA"), layer)


def mark_points(size, scale=1.0):
    """把 108 视口的 LOGO 路径映射到像素坐标。"""
    s = size / 108.0
    def p(x, y):
        x = 54 + (x - 54) * 0.62 * scale
        y = 54 + (y - 54) * 0.62 * scale
        return (x * s, y * s)
    L = [p(28, 24), p(39, 24), p(39, 64), p(72, 64), p(72, 75), p(28, 75)]
    spark = [p(56, 18), p(58.6, 25.4), p(66, 28), p(58.6, 30.6),
             p(56, 38), p(53.4, 30.6), p(46, 28), p(53.4, 25.4)]
    small = [(x * 0.78 + size * 0.11, y * 0.78 + size * 0.11) for x, y in spark]
    return L, spark, small


def launcher_icon(size, round_icon=False):
    bg = gradient((size, size), [C1, C2, C3])
    mask = Image.new("L", (size, size), 0)
    md = ImageDraw.Draw(mask)
    if round_icon:
        md.ellipse([0, 0, size - 1, size - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * 0.22), fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    d = ImageDraw.Draw(out)
    L, spark, small = mark_points(size)
    d.polygon(L, fill=(255, 255, 255, 255))
    d.polygon(spark, fill=(255, 255, 255, 255))
    d.polygon(small, fill=(255, 255, 255, 210))
    return out


def generate_icons():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, s in sizes.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        launcher_icon(s).save(folder / "ic_launcher.png")
        launcher_icon(s, True).save(folder / "ic_launcher_round.png")
    launcher_icon(512).save(ASSETS / "lumen-logo.png")
    print("icons ok")


def rounded_panel(base, box, fill, radius=26, outline=None):
    """在独立图层上绘制半透明面板，再合成回主图，避免 RGB 转换丢失 alpha。"""
    layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=1)
    return Image.alpha_composite(base, layer)


def generate_banner():
    w, h = 1280, 440
    img = Image.new("RGB", (w, h), BG)
    img = aurora(img, [
        (0.12, 0.10, 460, C1, 105),
        (0.46, 0.92, 420, C2, 90),
        (0.88, 0.18, 380, C3, 70),
    ], 1.0).convert("RGBA")

    # 左侧 LOGO
    icon = launcher_icon(150)
    img.alpha_composite(icon, (76, 118))

    d = ImageDraw.Draw(img)
    d.text((258, 128), "Lumen", font=font(88, True), fill=TEXT)
    d.text((262, 240), "流光网络 · 让每一次连接，都清晰可见", font=font(29), fill=SUB)
    img = rounded_panel(img, [262, 300, 520, 344], (*C1, 48), 22, (*C1, 120))
    d = ImageDraw.Draw(img)
    d.text((282, 308), "Kotlin  ·  Compose  ·  VpnService", font=font(18), fill=(190, 205, 255))

    # 右侧玻璃卡片
    panels = [
        (820, 96, 1210, 206, "ENCRYPTED DNS", "DoH / DoT · 0 leak"),
        (820, 224, 1210, 334, "ROUTING RULES", "DIRECT · REJECT · PROXY"),
    ]
    for x1, y1, x2, y2, title, sub in panels:
        img = rounded_panel(img, [x1, y1, x2, y2], (255, 255, 255, 26), 26, (255, 255, 255, 60))
        d = ImageDraw.Draw(img)
        d.ellipse([x1 + 24, y1 + 30, x1 + 42, y1 + 48], fill=(*C3, 255))
        d.text((x1 + 58, y1 + 26), title, font=font(19, True), fill=TEXT)
        d.text((x1 + 58, y1 + 58), sub, font=font(16), fill=SUB)
    img.convert("RGB").save(ASSETS / "banner.png", quality=95)
    print("banner ok")


def generate_preview():
    w, h = 720, 1360
    img = Image.new("RGB", (w, h), BG)
    img = aurora(img, [
        (0.12, 0.02, 560, C1, 95),
        (0.92, 0.16, 480, C2, 85),
        (0.60, 0.62, 460, C3, 60),
    ], 1.0).convert("RGBA")
    d = ImageDraw.Draw(img)

    # 顶栏
    d.rounded_rectangle([56, 46, 92, 82], radius=12, fill=(*C1, 255))
    d.text((66, 52), "L", font=font(24, True), fill=(255, 255, 255))
    d.text((106, 46), "Lumen", font=font(30, True), fill=TEXT)
    d.text((58, 92), "让每一次连接，都清晰可见", font=font(17), fill=SUB)
    d.rounded_rectangle([520, 52, 654, 84], radius=16, fill=(*C1, 48), outline=(*C1, 110), width=1)
    d.text((536, 58), "隐私网络", font=font(15), fill=(190, 205, 255))

    # 中央连接球
    cx, cy = 360, 300
    for r, a in [(150, 26), (128, 34), (106, 42)]:
        d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(*C1, a), width=2)
    for r, a in [(140, 20), (118, 16)]:
        d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(*C3, a), width=2)
    orb = gradient((126, 126), [C1, C2, C3])
    mask = Image.new("L", (126, 126), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, 125, 125], fill=255)
    img.paste(orb, (cx - 63, cy - 63), mask)
    inner = Image.new("RGBA", (106, 106), (11, 18, 32, 238))
    m2 = Image.new("L", (106, 106), 0)
    ImageDraw.Draw(m2).ellipse([0, 0, 105, 105], fill=255)
    img.paste(inner, (cx - 53, cy - 53), m2)
    d = ImageDraw.Draw(img)
    d.arc([cx - 24, cy - 24, cx + 24, cy + 24], 40, 320, fill=(*C2, 255), width=7)
    d.rectangle([cx - 4, cy - 40, cx + 4, cy - 6], fill=(*C2, 255))
    d.text((cx - 190, 472), "●  已连接 · 加密 DNS 隧道运行中", font=font(19, True), fill=TEXT)
    d.text((cx - 190, 507), "已处理 1,284 个 DNS 数据包 · 42.6 KB", font=font(15), fill=SUB)

    # 数据卡
    def card(box):
        nonlocal img, d
        img = rounded_panel(img, box, (255, 255, 255, 22), 28, (255, 255, 255, 46))
        d = ImageDraw.Draw(img)
    card((56, 548, 664, 714))
    labels = [("延迟", "42ms", C3), ("丢包", "0%", (62, 221, 166)), ("速度", "86M", C1), ("出口", "1.1.1.1", C2)]
    for i, (label, value, col) in enumerate(labels):
        x = 92 + i * 147
        d.text((x, 584), value, font=font(25, True), fill=(*col, 255))
        d.text((x, 628), label, font=font(14), fill=SUB)
    # 迷你曲线
    pts = [(92 + i * 18, 686 - (math.sin(i * 0.7) * 12 + i % 5 * 3)) for i in range(28)]
    d.line(pts, fill=(*C3, 220), width=3)

    d.text((58, 744), "当前场景", font=font(22, True), fill=TEXT)
    d.text((620, 750), "查看全部", font=font(15), fill=(*C1, 255))
    card((56, 786, 664, 896))
    d.rounded_rectangle([84, 816, 130, 862], radius=14, fill=(*C2, 70), outline=(*C2, 130), width=1)
    d.ellipse([96, 828, 118, 850], fill=(*C2, 255))
    d.text((150, 816), "均衡模式", font=font(21, True), fill=TEXT)
    d.text((150, 854), "日常使用，本地地址直连", font=font(15), fill=SUB)
    d.text((520, 826), "WARP · 自动", font=font(14), fill=(*C1, 255))

    d.text((58, 928), "快捷开关", font=font(22, True), fill=TEXT)
    card((56, 970, 664, 1182))
    rows = [("加密 DNS", "DNS over HTTPS"), ("路由模式", "智能分流"), ("广告拦截", "已开启"), ("分应用控制", "所有应用")]
    for i, (a, b) in enumerate(rows):
        y = 996 + i * 46
        d.rounded_rectangle([80, y, 116, y + 34], radius=10, fill=(*C1, 40))
        d.text((90, y + 6), "◈", font=font(17), fill=(*C1, 255))
        d.text((134, y + 5), a, font=font(18), fill=TEXT)
        d.text((500, y + 8), b, font=font(15), fill=SUB)

    img = rounded_panel(img, (0, 1252, w, h), (11, 18, 32, 240), 0, None)
    d = ImageDraw.Draw(img)
    tabs = ["首页", "节点", "场景", "工具", "设置"]
    for i, t in enumerate(tabs):
        x = 74 + i * 136
        d.ellipse([x - 12, 1304, x - 2, 1314], fill=(*C1, 255) if i == 0 else (*SUB, 160))
        d.text((x + 8, 1296), t, font=font(16), fill=(*C1, 255) if i == 0 else (*SUB, 255))
    img.convert("RGB").save(ASSETS / "preview-home.png", quality=95)
    print("preview ok")


if __name__ == "__main__":
    generate_icons()
    generate_banner()
    generate_preview()
