"""Theme token contrast audit for the eight WordFlow palettes.

Reads ``app/src/main/res/values/theme_palettes.xml``, computes WCAG 2.1 contrast
ratios for the token pairs that carry text, writes a CSV report and (with ``--fix``)
rewrites the palette XML so every enforced pair reaches its target while keeping the
original hue.

Targets
-------
BODY  = 4.5 : all body-size text roles (primary/secondary/hint/accent-as-text,
              status colours, filled-button labels).
DECOR = 3.0 : gradient end-stops used as decorative fills behind labels.
"""

from __future__ import annotations

import colorsys
import csv
import io
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PALETTE = ROOT / "app" / "src" / "main" / "res" / "values" / "theme_palettes.xml"
REPORT = ROOT / "docs" / "acceptance" / "evidence" / "WF-VNEXT" / "ui" / "theme-token-contrast.csv"

THEMES = ["tech", "light", "forest", "sakura", "mono", "ink", "paper", "dream"]
DARK = {"tech", "ink", "dream"}

BODY = 4.5
DECOR = 3.0

# (foreground_role, background_role, target, kind, side_to_adjust)
PAIRS = [
    ("text_primary", "bg", BODY, "body", "fg"),
    ("text_primary", "card", BODY, "body", "fg"),
    ("text_secondary", "bg", BODY, "body", "fg"),
    ("text_secondary", "card", BODY, "body", "fg"),
    ("text_hint", "bg", BODY, "body", "fg"),
    ("text_hint", "card", BODY, "body", "fg"),
    ("accent", "card", BODY, "body", "fg"),
    ("accent", "bg", BODY, "body", "fg"),
    ("success", "card", BODY, "body", "fg"),
    ("warning", "card", BODY, "body", "fg"),
    ("error", "card", BODY, "body", "fg"),
    # Filled-button labels stay white; the fill is darkened instead of flipping the label
    # to black, which would change every primary button in the app.
    ("on_primary", "primary", BODY, "body", "bg"),
    ("on_primary", "primary_end", DECOR, "decor", "bg"),
]


def srgb_to_linear(channel: float) -> float:
    return channel / 12.92 if channel <= 0.04045 else ((channel + 0.055) / 1.055) ** 2.4


def luminance(rgb) -> float:
    r, g, b = (srgb_to_linear(c) for c in rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def ratio(a, b) -> float:
    la, lb = luminance(a), luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def parse_hex(text: str):
    text = text.strip().lstrip("#")
    if len(text) == 8:
        text = text[2:]
    return tuple(int(text[i:i + 2], 16) / 255.0 for i in (0, 2, 4))


def to_hex(rgb) -> str:
    return "#" + "".join(f"{max(0, min(255, round(c * 255))):02X}" for c in rgb)


def adjust(rgb, bg_rgb, target: float):
    """Keep hue/saturation, move lightness away from the background until the target is met.

    The search runs against the 8-bit rounded output, so a margin is retried until the
    emitted hex value really satisfies the target (avoids 4.4999 rounding near-misses).
    """
    h, l, s = colorsys.rgb_to_hls(*rgb)
    bg_l = luminance(bg_rgb)
    goes_up = bg_l < 0.35  # dark background -> lighten the foreground colour

    def search(desired: float) -> float:
        lo, hi = (l, 1.0) if goes_up else (0.0, l)
        best = l
        for _ in range(60):
            mid = (lo + hi) / 2
            got = ratio(colorsys.hls_to_rgb(h, mid, s), bg_rgb)
            if got >= desired:
                best = mid
                if goes_up:
                    hi = mid
                else:
                    lo = mid
            else:
                if goes_up:
                    lo = mid
                else:
                    hi = mid
        return best

    if ratio(rgb, bg_rgb) >= target:
        return to_hex(rgb), False

    desired = target
    best = l
    for _ in range(40):
        best = search(desired)
        candidate = colorsys.hls_to_rgb(h, best, s)
        if ratio(parse_hex(to_hex(candidate)), bg_rgb) >= target:
            return to_hex(candidate), True
        desired += 0.02
    return to_hex(colorsys.hls_to_rgb(h, best, s)), True


def read_palette():
    text = PALETTE.read_text(encoding="utf-8")
    colors = {}
    for name, value in re.findall(r'<color name="([^"]+)">(#[0-9A-Fa-f]+)</color>', text):
        colors[name] = value
    return text, colors


def token_key(theme: str, role: str) -> str:
    return f"t_{theme}_{role}"


def main() -> int:
    do_fix = "--fix" in sys.argv
    text, colors = read_palette()
    rows = []
    pending = {}

    for theme in THEMES:
        for fg_role, bg_role, target, kind, side in PAIRS:
            fg_key, bg_key = token_key(theme, fg_role), token_key(theme, bg_role)
            if fg_key not in colors or bg_key not in colors:
                continue
            fg_hex = pending.get(fg_key, colors[fg_key])
            bg_hex = pending.get(bg_key, colors[bg_key])
            current = ratio(parse_hex(fg_hex), parse_hex(bg_hex))
            status = "PASS" if current >= target else "FAIL"
            new_hex = fg_hex
            if status == "FAIL":
                if side == "bg":
                    adjusted, changed = adjust(parse_hex(bg_hex), parse_hex(fg_hex), target)
                    if changed:
                        bg_hex = adjusted
                        pending[bg_key] = adjusted
                else:
                    adjusted, changed = adjust(parse_hex(fg_hex), parse_hex(bg_hex), target)
                    if changed:
                        new_hex = adjusted
                        pending[fg_key] = adjusted
            rows.append({
                "theme": theme,
                "foreground_role": fg_role,
                "background_role": bg_role,
                "kind": kind,
                "foreground": new_hex,
                "background": bg_hex,
                "target": f"{target:.2f}",
                "before": f"{current:.4f}",
                "after": f"{ratio(parse_hex(new_hex), parse_hex(bg_hex)):.4f}",
                "status_before": status,
            })

    # Re-evaluate after all pending edits so the report reflects the final values.
    for row in rows:
        final = ratio(parse_hex(row["foreground"]), parse_hex(row["background"]))
        row["after"] = f"{final:.4f}"
        row["status_after"] = "PASS" if final >= float(row["target"]) else "FAIL"

    REPORT.parent.mkdir(parents=True, exist_ok=True)
    with REPORT.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)

    failing_before = [r for r in rows if r["status_before"] == "FAIL"]
    failing_after = [r for r in rows if r["status_after"] == "FAIL"]
    print(f"pairs={len(rows)} fail_before={len(failing_before)} fail_after={len(failing_after)}")
    for row in failing_after:
        print("  STILL FAILING", row["theme"], row["foreground_role"], row["after"])

    if do_fix and pending:
        new_text = text
        for key, value in pending.items():
            new_text = re.sub(
                r'(<color name="%s">)#[0-9A-Fa-f]+(</color>)' % re.escape(key),
                r"\g<1>%s\g<2>" % value,
                new_text,
            )
        PALETTE.write_text(new_text, encoding="utf-8")
        print(f"patched {len(pending)} tokens in {PALETTE.name}")
    elif pending:
        print(f"dry-run: {len(pending)} tokens would change (use --fix)")
        for key, value in sorted(pending.items()):
            print(f"  {key}: {colors.get(key)} -> {value}")
    return 0 if not failing_after else 1


if __name__ == "__main__":
    raise SystemExit(main())
