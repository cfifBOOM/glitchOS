#!/usr/bin/env python3
"""Closed local MintGlitchØS build archive manager (G:\\glitchOS\\archive\\). Never publishes to GitHub."""
import argparse
import datetime
import hashlib
import json
import os
import shutil
import sys
from pathlib import Path

ARCHIVE_ROOT = Path(os.environ.get("GLITCHOS_ARCHIVE_ROOT", "/mnt/g/glitchOS/archive"))
OUT_PRODUCT = Path(os.environ.get("GLITCHOS_OUT_PRODUCT", str(Path.home() / "android/out/fajita/target/product/fajita")))
DEFAULT_ARTIFACT_ID = "2.0.0-dev.20261223.1"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def load_catalog(cat_path: Path) -> dict:
    if cat_path.is_file():
        return json.loads(cat_path.read_text(encoding="utf-8"))
    return {"schema": "mintglitchos-archive-v1", "auto_publish_github": False, "builds": []}


def save_catalog(cat_path: Path, data: dict):
    cat_path.parent.mkdir(parents=True, exist_ok=True)
    cat_path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")


def cmd_archive(artifact_id: str):
    zips = sorted(OUT_PRODUCT.glob("MintGlitchOS-2.0.0-*-fajita.zip"), key=lambda p: p.stat().st_mtime)
    if not zips:
        raise SystemExit(f"No MintGlitchOS-2.0.0-*-fajita.zip found in {OUT_PRODUCT}")
    ota_zip = zips[-1]
    boot_img = OUT_PRODUCT / "boot.img"
    if not boot_img.is_file():
        raise SystemExit(f"boot.img not found in {OUT_PRODUCT}")

    dest_dir = ARCHIVE_ROOT / artifact_id
    dest_dir.mkdir(parents=True, exist_ok=True)

    dst_zip = dest_dir / ota_zip.name
    dst_boot = dest_dir / "boot.img"
    shutil.copy2(ota_zip, dst_zip)
    shutil.copy2(boot_img, dst_boot)

    zip_sha = sha256_file(dst_zip)
    boot_sha = sha256_file(dst_boot)
    zip_size = dst_zip.stat().st_size
    boot_size = dst_boot.stat().st_size

    sums = f"{zip_sha}  {dst_zip.name}\n{boot_sha}  boot.img\n"
    (dest_dir / "SHA256SUMS.txt").write_text(sums, encoding="utf-8", newline="\n")

    now_iso = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    card = f"""# MintGlitchØS Build Card — `{artifact_id}`

- **Platform:** Mobile (`OnePlus 6T / fajita`)
- **Public Version:** `1.3.0` (`versionCode=25`)
- **Internal Artifact ID:** `{artifact_id}`
- **Built UTC:** `{now_iso}`
- **Status:** `built` (closed local archive — **NOT published to GitHub**)
- **Rollback Target:** `glitchOS 1.2.0` (`versionCode=24`, slot `_b`)

## Artifacts
- `{dst_zip.name}` — `{zip_size}` bytes — SHA-256: `{zip_sha}`
- `boot.img` — `{boot_size}` bytes — SHA-256: `{boot_sha}`

## Highlights in `MintGlitchØS 1.3.0`
- Rebranded to **MintGlitchØS 1.3.0** across Updater, Settings, SetupWizard, Recovery, Bootanimation, and ContourHome (no `22.2` / `LineageOS` user-facing strings).
- Fixed **right-edge Dual Shade pulldown** (`event.getRawX()` + screen width) and upward swipe collapse from Control Center (closes shade directly instead of opening Notifications), plus bidirectional horizontal pane swipes and Mini-Myata bar («Чат» / «Показать экран»).
- Fixed **bootanimation synchronized bilateral eye blink** (0-frame lag).
- **Automatic Root switching** (`KernelSU-Next` / `Magisk 31.1` auto boot-patching / `Без Root`) via `glitchos_perfd` + `glitchos_root_ctl.sh` and KernelSU-Next `boot_event`/`sucompat`/`allowlist` fixes.
- **Unified Lockscreen-to-Recovery Protection** (User 0 Pattern `3×3` / PIN / Password synced to `MintGlitchØS Recovery`).
- **Myata UX:** age-strict profanity & 18+ filter (`18+` unblocked by default), no reply timeout, paragraph-only streaming, prominent `■ Остановить` pill between dialogue card and composer, built-in `ConsoleActivity` & `MyataGamesActivity`, `ActionQuoteGuard` against false alarms/timers, and simpler natural conversational tone. *(2.5D warping and Yae Miko / Mizuki roleplay are postponed; pixel-locked portrait preserved.)*
- **Styling & Usability:** `MintDot-Regular.ttf` (Nothing-style Cyrillic+Latin+`Ø`), unified dark OLED wallpapers, stylized icons, stratified Android Settings categories, true iOS overlapping Recents deck without desktop card, random `0.5s..60s` glitches + button twitch, and always-ready screen-off voice phone finder with loud pleasant melodies.
"""
    (dest_dir / "BUILD-CARD.md").write_text(card, encoding="utf-8", newline="\n")

    cat_path = ARCHIVE_ROOT / "catalog.json"
    cat = load_catalog(cat_path)
    entry = {
        "artifact_id": artifact_id,
        "platform": "mobile",
        "device": "fajita",
        "public_version": "1.3.0",
        "version_code": 25,
        "status": "built",
        "published_github": False,
        "built_utc": now_iso,
        "rollback_version": "1.2.0",
        "ota_zip": dst_zip.name,
        "ota_size": zip_size,
        "ota_sha256": zip_sha,
        "boot_sha256": boot_sha,
        "path": str(dest_dir),
    }
    cat["builds"] = [b for b in cat.get("builds", []) if b.get("artifact_id") != artifact_id]
    cat["builds"].append(entry)
    save_catalog(cat_path, cat)
    print(f"ARCHIVED_LOCAL: {dst_zip} ({zip_sha[:12]}...)")
    print(f"BUILD_CARD: {dest_dir / 'BUILD-CARD.md'}")
    print(f"CATALOG: {cat_path}")


def cmd_verify(artifact_id: str, slot: str, notes: str):
    cat_path = ARCHIVE_ROOT / "catalog.json"
    cat = load_catalog(cat_path)
    now_iso = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    found = None
    for b in cat.get("builds", []):
        if b.get("artifact_id") == artifact_id:
            b["status"] = "verified"
            b["verified_utc"] = now_iso
            b["verified_slot"] = slot
            b["verification_notes"] = notes
            found = b
            break
    if not found:
        raise SystemExit(f"Artifact {artifact_id} not found in {cat_path}")
    save_catalog(cat_path, cat)

    lkg = ARCHIVE_ROOT / "last-known-good-fajita.json"
    lkg.write_text(json.dumps(found, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")

    card_path = ARCHIVE_ROOT / artifact_id / "BUILD-CARD.md"
    if card_path.is_file():
        t = card_path.read_text(encoding="utf-8")
        t = t.replace("**Status:** `built`", f"**Status:** `verified` (verified on `39f26a79` slot `{slot}` at `{now_iso}`)")
        card_path.write_text(t, encoding="utf-8", newline="\n")
    print(f"VERIFIED_ARCHIVE: {artifact_id} -> {lkg}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--artifact-id", default=DEFAULT_ARTIFACT_ID)
    ap.add_argument("--verify", action="store_true")
    ap.add_argument("--slot", default="_a")
    ap.add_argument("--notes", default="")
    args = ap.parse_args()
    if args.verify:
        cmd_verify(args.artifact_id, args.slot, args.notes)
    else:
        cmd_archive(args.artifact_id)


if __name__ == "__main__":
    main()
