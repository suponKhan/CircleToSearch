#!/usr/bin/env python3
"""Chip catalog generator / validator (Module Chip System, M20 groundwork).

The in-repo chip catalog (``app/src/main/assets/chip_catalog.json``) is the
data source for the future in-app Chip Store: id, privacy tier, wave,
module class, size and author for every chip.

This script keeps that JSON honest:

  * it parses ``ChipRegistry.kt`` for the canonical ordered chip list,
  * it reads each chip's declared ``id`` and ``tier`` straight from the
    Kotlin source in ``chip/modules/``,
  * it merges human metadata (wave, summary, author) from the table below,
  * and it either WRITES the catalog (default) or VALIDATES it
    (``--check``) — exiting 1 on drift, so CI fails when someone adds a
    chip to the registry without adding its catalog entry (or vice versa).

Adding a chip therefore stays a two-line convention: one line in
``ChipRegistry.all`` plus one entry in META below.

Usage:
    python3 scripts/chip_catalog.py            # regenerate the catalog
    python3 scripts/chip_catalog.py --check    # CI: fail on drift
"""

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REGISTRY_KT = ROOT / "app/src/main/java/com/akslabs/circletosearch/chip/ChipRegistry.kt"
MODULES_DIR = ROOT / "app/src/main/java/com/akslabs/circletosearch/chip/modules"
CATALOG_JSON = ROOT / "app/src/main/assets/chip_catalog.json"

VALID_TIERS = ["OFFLINE", "DEVICE_MODEL", "SYSTEM_AI", "CLOUD_OPT_IN"]

# Human metadata that cannot be derived from code. Keyed by chip id —
# the same key that must appear in ChipRegistry.kt and in the catalog.
META = {
    "ocr.extract": {"wave": 1, "summary": "OCR Studio: tiled Tesseract pass, clean text with per-line segments and raw nodes"},
    "dict.lookup": {"wave": 1, "summary": "Offline dictionary lookup through the pluggable DictionaryProvider bridge (StarDict)"},
    "tts.read": {"wave": 1, "summary": "Read aloud with on-device TTS, per-sentence karaoke events, pause/resume/stop"},
    "copy.text": {"wave": 1, "summary": "Unicode-audited copy to clipboard (NFC, invisibles, ligatures, quotes)"},
    "qr.scan": {"wave": 1, "summary": "Multi-resolution QR / barcode scan inside the circled selection"},
    "text.entities": {"wave": 2, "summary": "Phone/email/URL/tracking/IBAN/checksum/date detection with tap actions"},
    "text.convert": {"wave": 2, "summary": "Offline unit math (kg, mi, F, mph...) plus manual-rate currency conversion"},
    "text.translit": {"wave": 2, "summary": "Bangla <-> Banglish transliteration, auto direction detection"},
    "text.summarize": {"wave": 2, "summary": "Extractive TextRank summary with original-order sentence offsets"},
    "tts.word": {"wave": 2, "summary": "Single-word pronunciation with dictionary phonetics, loopable for practice"},
}

SCHEMA = 1
AUTHOR = "suponKhan"
# Code-only chips ship inside the APK; model packs would list a real size.
CODE_ONLY_SIZE_KB = 0


def parse_registry() -> list[str]:
    """Ordered chip constructor names from ChipRegistry.all's listOf(...)."""
    src = REGISTRY_KT.read_text(encoding="utf-8")
    start = src.find("val all: List<Chip>")
    end = src.find("val actions", start)
    if start < 0 or end < 0:
        sys.exit("FATAL: could not locate the all/actions block in ChipRegistry.kt")
    block = src[start:end]
    return re.findall(r"(\w+Chip)\(\)", block)


def parse_chips(constructors: list[str]) -> list[dict]:
    """id/tier/class for every chip constructor, from the Kotlin sources."""
    out = []
    for ctor in constructors:
        path = MODULES_DIR / f"{ctor}.kt"
        if not path.is_file():
            sys.exit(f"FATAL: {ctor} has no file at {path}")
        src = path.read_text(encoding="utf-8")
        id_m = re.search(r'override val id: String = "([^"]+)"', src)
        tier_m = re.search(r"override val tier:.*?ChipTier\.(\w+)", src)
        if not id_m or not tier_m:
            sys.exit(f"FATAL: {ctor}.kt does not declare id/tier in the standard form")
        chip_id = id_m.group(1)
        tier = tier_m.group(1)
        if tier not in VALID_TIERS:
            sys.exit(f"FATAL: {ctor}.kt declares unknown tier {tier}")
        if chip_id not in META:
            sys.exit(
                f"FATAL: chip '{chip_id}' ({ctor}) is registered but has no META entry.\n"
                "       Add one line to META in scripts/chip_catalog.py."
            )
        out.append(
            {
                "id": chip_id,
                "tier": tier,
                "wave": META[chip_id]["wave"],
                "module": f"com.akslabs.circletosearch.chip.modules.{ctor}",
                "summary": META[chip_id]["summary"],
                "author": AUTHOR,
                "sizeKb": CODE_ONLY_SIZE_KB,
            }
        )
    return out


def build_catalog() -> dict:
    chips = parse_chips(parse_registry())
    return {"schema": SCHEMA, "chips": chips}


def render(catalog: dict) -> str:
    return json.dumps(catalog, indent=2, ensure_ascii=False) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="validate instead of writing")
    parser.add_argument("--json", type=Path, default=CATALOG_JSON, help="catalog path")
    args = parser.parse_args()

    catalog = build_catalog()
    rendered = render(catalog)

    # Catalog-only ids (JSON entries with no registry chip) are also drift.
    json_ids = [c["id"] for c in catalog["chips"]]
    known = set(META)
    if set(json_ids) - known:
        sys.exit(f"FATAL: META has entries not produced by the registry: {set(json_ids) - known}")

    if args.check:
        if not args.json.is_file():
            print(f"FAIL: catalog missing at {args.json}")
            return 1
        current = args.json.read_text(encoding="utf-8")
        if current != rendered:
            print("FAIL: chip catalog is out of date with ChipRegistry.kt / chip sources.")
            print("      Run: python3 scripts/chip_catalog.py")
            return 1
        print(f"OK: chip catalog matches ({len(json_ids)} chips)")
        return 0

    args.json.parent.mkdir(parents=True, exist_ok=True)
    args.json.write_text(rendered, encoding="utf-8")
    print(f"wrote {args.json} ({len(json_ids)} chips)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
