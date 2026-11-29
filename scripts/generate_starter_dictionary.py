#!/usr/bin/env python3
"""Generate the bundled starter dictionary for Circle to Search.

Produces a compact StarDict set (starter.ifo / starter.idx / starter.dict)
from a local clone of GCIDE (GNU Collaborative International Dictionary of
English), plus LICENSE and NOTICE files — see docs/circle_actions_spec.md
section 2.3.

The output is one-line, plain-text (m-type) definitions:

    starter.ifo     StarDict metadata (sametypesequence=m)
    starter.idx     word\0 offset:u32be size:u32be, sorted byte-wise
    starter.dict    definition UTF-8 + NUL per entry
    LICENSE         GPL statement (GCIDE is GPL, same license as this app)
    NOTICE          provenance and build parameters

Maintainer step (the output is committed, not generated at build time):

    git clone https://git.savannah.gnu.org/r/gcide.git
    python3 scripts/generate_starter_dictionary.py --gcide-dir ./gcide \
        --out-dir app/src/main/assets/dictionaries/starter --max-words 20000

Optionally rank headwords by a frequency list (one word per line, most
common first) instead of proportional-per-letter sampling:

    --frequency-file wordlist.txt

GCIDE markup note: current releases mark headwords with <hw>…</hw> and
definitions with <def>…</def> inside <p>…</p> paragraphs; older releases
used <ent>…</ent>. Both are supported here. If GCIDE changes its markup,
adjust HEADWORD_RE / DEF_RE — the self-check at the end will still validate
the generated set.
"""

import argparse
import re
import sys
from pathlib import Path

IFO_HEADER = "StarDict's dict ifo file"
MAX_DEF_CHARS = 180

# Current GCIDE markup; old releases used <ent>. Support both.
PARAGRAPH_RE = re.compile(r"<p>.*?</p>", re.S)
HEADWORD_RE = re.compile(r"<(?:hw|ent)>(.*?)</(?:hw|ent)>", re.S)
DEF_RE = re.compile(r"<def>(.*?)</def>", re.S)
ANY_TAG_RE = re.compile(r"<[^>]*>")
WHITESPACE_RE = re.compile(r"\s+")
ENTITIES = (("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"),
            ("&quot;", '"'), ("&apos;", "'"))
# A headword for the starter: pure ASCII letters (no dots, digits, spaces).
PLAIN_WORD_RE = re.compile(r"^[A-Za-z]{2,20}$")


def strip_tags(markup: str) -> str:
    return WHITESPACE_RE.sub(" ", ANY_TAG_RE.sub("", markup)).strip()


def decode_entities(text: str) -> str:
    for entity, replacement in ENTITIES:
        text = text.replace(entity, replacement)
    return text


def first_definition(paragraph: str) -> str:
    """Best-effort one-line definition for an entry."""
    match = DEF_RE.search(paragraph)
    text = strip_tags(match.group(1)) if match else strip_tags(paragraph)
    text = decode_entities(text)
    if not text:
        return ""
    if len(text) > MAX_DEF_CHARS:
        text = text[:MAX_DEF_CHARS].rsplit(" ", 1)[0] + "…"
    return text


def parse_gcide(gcide_dir: Path):
    """Yields (headword, definition) pairs from CIDE.[A-Z] files."""
    files = sorted(gcide_dir.glob("CIDE.[A-Z]"))
    if not files:
        # Older releases shipped lowercase names.
        files = sorted(gcide_dir.glob("cide.[a-z]"))
    if not files:
        raise SystemExit(f"error: no CIDE.* files found in {gcide_dir}")

    for path in files:
        content = path.read_text(encoding="utf-8", errors="replace")
        for paragraph in PARAGRAPH_RE.finditer(content):
            body = paragraph.group(0)
            head = HEADWORD_RE.search(body)
            if not head:
                continue
            # No whitespace mangling: a multi-word headword must fail the
            # PLAIN_WORD_RE check rather than be glued into a fake word.
            word = strip_tags(head.group(1))
            if not PLAIN_WORD_RE.match(word):
                continue
            definition = first_definition(body)
            if definition:
                yield word, definition


def select_words(entries, max_words, frequency_file):
    """Dedupe and pick up to max_words entries.

    With --frequency-file: words are taken in the list's order (rank),
    falling back to proportional-per-letter sampling for the rest.
    Without it: proportional sampling across first letters, so the set is
    a balanced alphabetical sample of GCIDE.
    """
    by_word = {}
    for word, definition in entries:
        key = word.lower()
        if key not in by_word:
            by_word[key] = (word, definition)

    chosen = []
    if frequency_file:
        with open(frequency_file, encoding="utf-8") as fh:
            for line in fh:
                ranked = line.strip().lower()
                if ranked in by_word:
                    chosen.append(by_word.pop(ranked))
                    if len(chosen) >= max_words:
                        return chosen

    # Proportional per-letter budget over what remains.
    remaining = sorted(by_word.values())
    if not remaining:
        return chosen
    budget = max_words - len(chosen)
    if budget <= 0:
        return chosen
    by_letter = {}
    for item in remaining:
        by_letter.setdefault(item[0].lower(), []).append(item)
    share = {letter: (budget * len(items) + len(remaining) - 1) // len(remaining)
             for letter, items in by_letter.items()}
    for letter, items in by_letter.items():
        chosen.extend(items[:share[letter]])
    return chosen[:max_words]


def u32be(value: int) -> bytes:
    return value.to_bytes(4, "big")


def build_stardict(selected, out_dir: Path):
    # Byte-wise (strcmp) sorted index, as StarDict requires.
    selected = sorted(selected, key=lambda e: e[0].encode("utf-8"))

    dict_blob = bytearray()
    index = bytearray()
    for word, definition in selected:
        offset = len(dict_blob)
        payload = definition.encode("utf-8")
        dict_blob += payload + b"\x00"
        index += word.encode("utf-8") + b"\x00" + u32be(offset) + u32be(len(payload) + 1)

    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "starter.dict").write_bytes(dict_blob)
    (out_dir / "starter.idx").write_bytes(index)
    (out_dir / "starter.ifo").write_text(
        f"{IFO_HEADER}\n"
        "version=2.4.2\n"
        "bookname=GCIDE Starter (Webster 1913 derived)\n"
        f"wordcount={len(selected)}\n"
        f"idxfilesize={len(index)}\n"
        "sametypesequence=m\n",
        encoding="utf-8",
    )
    return len(selected), len(index), len(dict_blob)


def self_check(out_dir: Path, expected_count: int):
    """Re-walk the generated .idx: count and sortedness must hold."""
    idx = (out_dir / "starter.idx").read_bytes()
    words = []
    pos = 0
    while pos < len(idx):
        end = idx.index(b"\x00", pos)
        words.append(idx[pos:end])
        pos = end + 1 + 8
    if len(words) != expected_count:
        raise SystemExit(f"self-check failed: wordcount {expected_count} != {len(words)}")
    for a, b in zip(words, words[1:]):
        if a >= b:
            raise SystemExit(f"self-check failed: index not sorted ({a!r} >= {b!r})")


def write_notices(out_dir: Path, count: int):
    (out_dir / "LICENSE").write_text(
        "The GCIDE Starter dictionary bundled with Circle to Search is\n"
        "derived from GCIDE - GNU Collaborative International Dictionary\n"
        "of English, Copyright (c) various contributors, licensed under the\n"
        "GNU General Public License (version 3 or later), the same license\n"
        "as this application. The full license text is available at\n"
        "https://www.gnu.org/licenses/gpl-3.0.txt and in the LICENSE file\n"
        "at the root of this repository.\n",
        encoding="utf-8",
    )
    (out_dir / "NOTICE").write_text(
        "Bundled starter dictionary for the Circle to Search Dictionary\n"
        "action.\n\n"
        f"Entries: {count} one-line plain-text definitions (m-type).\n"
        "Generated by scripts/generate_starter_dictionary.py from GCIDE\n"
        "(https://gcide.gnu.org.ua, git.savannah.gnu.org/cgit/gcide.git),\n"
        "which is derived from Webster's Revised Unabridged Dictionary\n"
        "(1913) supplemented by WordNet and volunteer contributions.\n\n"
        "Regenerate with:\n"
        "  git clone https://git.savannah.gnu.org/r/gcide.git\n"
        "  python3 scripts/generate_starter_dictionary.py \\\n"
        "      --gcide-dir ./gcide --out-dir .\n\n"
        "The parser engine is script-agnostic: users can sideload any\n"
        "StarDict set (including English-Bangla pairs); this starter is\n"
        "only a default. See docs/circle_actions_spec.md section 2.3.\n",
        encoding="utf-8",
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--gcide-dir", required=True, type=Path,
                        help="path to a local GCIDE clone or release tarball")
    parser.add_argument("--out-dir", type=Path,
                        default=Path(__file__).resolve().parent.parent
                        / "app/src/main/assets/dictionaries/starter",
                        help="output directory (default: app assets)")
    parser.add_argument("--max-words", type=int, default=20000,
                        help="headword budget (default: 20000; spec: 15-25k)")
    parser.add_argument("--frequency-file", type=Path, default=None,
                        help="optional wordlist (one word per line, most common first)")
    args = parser.parse_args()

    entries = list(parse_gcide(args.gcide_dir))
    if not entries:
        raise SystemExit("error: no usable entries parsed — GCIDE markup changed?")
    print(f"parsed {len(entries)} candidate entries from GCIDE")

    selected = select_words(entries, args.max_words, args.frequency_file)
    count, idx_size, dict_size = build_stardict(selected, args.out_dir)
    self_check(args.out_dir, count)
    write_notices(args.out_dir, count)

    print(f"wrote {count} entries to {args.out_dir}")
    print(f"  starter.idx  {idx_size} bytes")
    print(f"  starter.dict {dict_size} bytes")
    if dict_size > 4 * 1024 * 1024:
        print("warning: starter exceeds the 4 MB budget — lower --max-words",
              file=sys.stderr)


if __name__ == "__main__":
    main()
