#!/usr/bin/env python3
"""Generate Almontaqa 4.0 Android launcher icons and refresh web PWA icons from icon.svg."""

import math
import os
import subprocess
import tempfile
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES_DIR = os.path.join(ROOT, "android-app", "app", "src", "main", "res")

MIPMAP_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def lerp_color(c1, c2, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(round(a + (b - a) * t)) for a, b in zip(c1, c2))


def linear_gradient_image(size, c1, c2):
    """Create a diagonal (top-left -> bottom-right) RGBA gradient image."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    px = img.load()
    denom = max(1, (size - 1) * 2)
    for y in range(size):
        for x in range(size):
            t = (x + y) / denom
            r, g, b = lerp_color(c1, c2, t)
            px[x, y] = (r, g, b, 255)
    return img


def render_master_icon(size=1024, full_bleed=False):
    """Render the exact Almontaqa 4.0 icon mark using supersampling."""
    scale = 2
    s = size * scale

    bg_grad = linear_gradient_image(s, (0x1E, 0x29, 0x3B), (0x0F, 0x17, 0x2A))
    canvas = Image.new("RGBA", (s, s), (0, 0, 0, 0))

    if full_bleed:
        canvas.paste(bg_grad, (0, 0))
    else:
        mask = Image.new("L", (s, s), 0)
        md = ImageDraw.Draw(mask)
        pad = int(round(s * 0.02))
        radius = int(round(s * 0.24))
        md.rounded_rectangle([pad, pad, s - pad, s - pad], radius=radius, fill=255)
        canvas.paste(bg_grad, (0, 0), mask)

    # Helper to convert viewBox (0..100) coordinates to supersampled px
    def p(v):
        return v * s / 100.0

    # Four focus corner brackets (#F8FAFC, opacity 0.92, stroke-width 6.5, rounded caps)
    bracket_layer = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bracket_layer)
    stroke_w = int(round(p(6.5)))
    stroke_color = (0xF8, 0xFA, 0xFC, int(round(255 * 0.92)))

    def draw_corner(cx, cy, sx, sy):
        # Corner arc centered at (cx + sx*9, cy + sy*9) with radius 9
        r = p(9.0)
        arm = p(8.0)
        # Draw arc via polyline + circular cap ends for crisp anti-aliased strokes
        arc_cx = p(cx) + sx * r
        arc_cy = p(cy) + sy * r
        pts = []
        # Straight vertical segment
        pts.append((p(cx), arc_cy + sy * arm))
        pts.append((p(cx), arc_cy))
        # Quarter arc
        start_angle = math.atan2(p(cy) - arc_cy, arc_cx - arc_cx)
        # Explicit angles based on quadrant
        if sx > 0 and sy > 0:      # top-left corner: 180 -> 270 deg
            angles = [math.radians(a) for a in range(180, 271, 5)]
        elif sx < 0 and sy > 0:    # top-right corner: 0 -> -90 deg
            angles = [math.radians(a) for a in range(0, -91, -5)]
        elif sx < 0 and sy < 0:    # bottom-right corner: 0 -> 90 deg
            angles = [math.radians(a) for a in range(0, 91, 5)]
        else:                      # bottom-left corner: 180 -> 90 deg
            angles = [math.radians(a) for a in range(180, 89, -5)]
        for ang in angles:
            pts.append((arc_cx + r * math.cos(ang), arc_cy + r * math.sin(ang)))
        # Straight horizontal segment
        pts.append((arc_cx + sx * arm, p(cy)))

        bd.line(pts, fill=stroke_color, width=stroke_w, joint="curve")
        # Rounded end caps
        half = stroke_w / 2.0
        for ex, ey in (pts[0], pts[-1]):
            bd.ellipse([ex - half, ey - half, ex + half, ey + half], fill=stroke_color)

    draw_corner(19, 19, 1, 1)
    draw_corner(81, 19, -1, 1)
    draw_corner(81, 81, -1, -1)
    draw_corner(19, 81, 1, -1)

    canvas = Image.alpha_composite(canvas, bracket_layer)

    # Rounded play triangle (teal gradient #2DD4BF -> #0D9488)
    play_mask = Image.new("L", (s, s), 0)
    pd = ImageDraw.Draw(play_mask)
    tri = [(p(43), p(35.5)), (p(69.5), p(50)), (p(43), p(64.5))]
    pd.polygon(tri, fill=255)
    # Soften corners cleanly by drawing a rounded stroke around the triangle
    corner_w = int(round(p(4.0)))
    pd.line(tri + [tri[0]], fill=255, width=corner_w, joint="curve")
    half_c = corner_w / 2.0
    for tx, ty in tri:
        pd.ellipse([tx - half_c, ty - half_c, tx + half_c, ty + half_c], fill=255)

    play_grad = linear_gradient_image(s, (0x2D, 0xD4, 0xBF), (0x0D, 0x94, 0x88))
    play_layer = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    play_layer.paste(play_grad, (0, 0), play_mask)
    canvas = Image.alpha_composite(canvas, play_layer)

    return canvas.resize((size, size), Image.Resampling.LANCZOS)


def make_round(img):
    size = img.size[0]
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    d.ellipse([0, 0, size - 1, size - 1], fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def try_render_svg_with_chrome(svg_path, size=1024):
    chrome = "/usr/bin/google-chrome"
    if not os.path.exists(chrome):
        return None
    try:
        with open(svg_path, "r", encoding="utf-8") as f:
            svg_text = f.read()
        with tempfile.TemporaryDirectory() as td:
            html_path = os.path.join(td, "icon.html")
            png_path = os.path.join(td, "icon.png")
            with open(html_path, "w", encoding="utf-8") as f:
                f.write(
                    f"<!doctype html><html><body style='margin:0;padding:0;background:transparent;overflow:hidden'>"
                    f"<div style='width:{size}px;height:{size}px;display:flex'>{svg_text}</div>"
                    f"</body></html>"
                )
            subprocess.run(
                [
                    chrome,
                    "--headless=new",
                    "--no-sandbox",
                    "--disable-gpu",
                    "--default-background-color=00000000",
                    f"--window-size={size},{size}",
                    f"--screenshot={png_path}",
                    f"file://{html_path}",
                ],
                check=True,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=20,
            )
            if os.path.exists(png_path):
                img = Image.open(png_path).convert("RGBA")
                return img.resize((size, size), Image.Resampling.LANCZOS)
    except Exception:
        return None
    return None


def main():
    svg_path = os.path.join(ROOT, "icon.svg")
    master = try_render_svg_with_chrome(svg_path, 512)
    if master is None:
        print("Using Pillow supersampled renderer for Almontaqa 4.0 icon.")
        master = render_master_icon(512, full_bleed=False)
    else:
        print("Rendered exact icon.svg via headless Chrome.")

    legacy_sq_master = render_master_icon(512, full_bleed=True)
    round_master = make_round(legacy_sq_master)

    for folder, size in MIPMAP_SIZES.items():
        out_dir = os.path.join(RES_DIR, folder)
        os.makedirs(out_dir, exist_ok=True)
        sq = legacy_sq_master.resize((size, size), Image.Resampling.LANCZOS)
        rd = round_master.resize((size, size), Image.Resampling.LANCZOS)
        sq.save(os.path.join(out_dir, "ic_launcher.png"), "PNG")
        rd.save(os.path.join(out_dir, "ic_launcher_round.png"), "PNG")
        print(f"Generated {folder}: {size}x{size}")

    # Refresh web PWA icons to match Almontaqa 4.0 identity
    for filename, size in (
        ("icon-512.png", 512),
        ("icon-192.png", 192),
        ("apple-touch-icon-180.png", 180),
        ("favicon-96x96.png", 96),
    ):
        icon = master.resize((size, size), Image.Resampling.LANCZOS)
        icon.save(os.path.join(ROOT, filename), "PNG")
        print(f"Refreshed {filename}: {size}x{size}")


if __name__ == "__main__":
    main()
