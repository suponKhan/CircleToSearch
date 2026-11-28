# Circle Actions — Modular Actions: Dictionary + Read Aloud

## Overview

Turn the current hardcoded engine list into a registry of modular "circle
actions". Everything a user can circle — a web search engine, a dictionary
lookup, read-aloud, copy, a QR scan — becomes a `CircleAction` with a stable
id, so actions can be enabled and disabled from a single settings surface, and
new actions can be added with one file plus one registry line.

This document pins the agreed design: modular chips, a Dictionary action and
a Read Aloud action, sideloaded plus bundled StarDict dictionaries, a hybrid
card-then-sheet result UI, tap-chips for multi-word selections, script-
agnostic dictionary support, and a full-Unicode copy audit. Everything is
toggleable per action.

## Decision log

| Topic | Decision |
| --- | --- |
| Chip system | Registry of `CircleAction` modules (`feature/action-registry`) |
| New actions | Dictionary ("define") + Read Aloud (local TTS) |
| Dictionary format | StarDict (`.ifo/.idx/.dict(.dz)/.syn`), parsed in-app, no new dependencies |
| Dictionary sources | Sideload via file import + small bundled GCIDE-derived starter |
| Result UI | Hybrid: anchored card at the tapped word, expands into a bottom sheet |
| Multi-word selections | Tap-chips in reading order plus a whole-phrase option |
| Languages | Parser is script-agnostic; any StarDict set works, incl. English↔Bangla |
| Copy | Full-Unicode audit of the copy chain (multi-language OCR, clipboard) |
| Settings | Per-action toggles keyed by stable action id |

## 1. Module registry (M1)

### 1.1 CircleAction interface

```kotlin
// data/CircleAction.kt
enum class Capability { SCREENSHOT, OCR_WORD_BOUNDS }  // what the action needs
enum class ActionGroup { WEB_ENGINES, TEXT_ACTIONS, SCANNERS }  // settings grouping

interface CircleAction {
    val id: String                 // stable pref key, e.g. "web.google", "dict.lookup", "tts.read"
    val labelRes: Int
    val descriptionRes: Int
    val icon: ImageVector
    val group: ActionGroup
    val capabilities: Set<Capability>
}

data class WebSearchAction(val engine: SearchEngine) : CircleAction  // wraps the existing sealed class untouched → low merge conflict with upstream
object DictionaryAction : CircleAction   // OCR → lookup → card/sheet
object ReadAloudAction : CircleAction    // OCR → local TTS
object CopyTextAction : CircleAction     // existing copy flow becomes a module
object QrScanAction : CircleAction       // existing QR flow becomes a module
```

- `data/ActionRegistry.kt`: ordered list of all actions; enabled/disabled
  state lives in `utils/ActionPreferences.kt` (`is_enabled_<id>`,
  SharedPreferences, mirroring the other `*Preferences` classes in `utils/`).
- Defaults: the four web engines enabled; future modules disabled until
  their milestone ships.

### 1.2 Integration points (what actually changes in this repo)

The original sketch assumed the engine switch lived in the accessibility
service. In this codebase the flow is:
`CircleToSearchAccessibilityService` captures the screenshot and starts
`OverlayActivity`; `CircleToSearchScreen` builds the engine tab row from
`SearchEngine.values()` plus the order saved in `UIPreferences`. So M1
integrates at:

- `ui/CircleToSearchScreen.kt` — the tab list additionally filters by
  enabled web actions, preserving the user's custom engine order. With
  default settings the behavior is byte-identical to today.
- `ui/SettingsScreen.kt` — one new entry row opens `ActionsSettingsScreen`.
  The existing reorder UI is untouched.
- `data/SearchEngine.kt` is NOT modified (engines are wrapped by
  `WebSearchAction`).

Dispatch for non-web actions (M3+): when dictionary / read-aloud chips join
the tab row, a tap branches before the WebView path — web actions keep
today's upload/URL pipeline exactly, other actions run their own handler
(local OCR → dictionary card / TTS) since they are not URL-based.

### 1.3 Settings (M1)

`ui/ActionsSettingsScreen.kt` — Material 3 bottom sheet following the
`SettingsScreen` pattern, grouped by `ActionGroup`:

- **Web engines**: Google, Bing, Yandex, TinEye — toggle each tab on/off;
  the last enabled engine cannot be disabled (toast).
- **Text actions**: Dictionary, Read Aloud, Copy Text — rendered as
  "Coming soon" until M3/M4 wire them (same convention as the existing
  Translate toast).
- **Scanners**: Scan QR — same.

## 2. Dictionary action (M2: parser core · M3: chip + UI)

### 2.1 Flow

1. Circle → existing crop → Dictionary chip tapped.
2. `TesseractEngine.extractText(context, bitmap)` reused as-is — it already
   returns `TextNode`s with `fullText`, `bounds`, and per-`Word` text/bounds.
3. **1 word** (and "auto-lookup single word" pref on): normalize → lookup →
   anchored card immediately.
   **Multiple words**: `WordChipsRow` — words in reading order (line, then
   left) plus a "whole phrase" chip; tapping a word also works directly on
   the OCR overlay since word bounds are already available.
   **0 words**: existing friendly-message path (`FriendlyMessageManager`).
4. Lookup pipeline, in order: exact match → case-insensitive match → `.syn`
   synonym file → simple English lemma pass (`-s/-es/-ed/-ing/'s` with
   doubling fixes; no-op for non-Latin scripts) → miss shows nearest-prefix
   suggestions from the index neighborhood + "Search web instead"
   (off by default, privacy pref).
5. Card/sheet actions: Copy (raw Unicode string), Speak (routes to the TTS
   module), Open in web dictionary (toggleable).

### 2.2 StarDict parsing notes

A set is files sharing a basename: `.ifo`, `.idx`, `.dict` or `.dict.dz`,
optional `.syn`.

- **`.ifo`** — UTF-8 `key=value` header. Read `bookname`, `wordcount`,
  `idxfilesize`, optional `sametypesequence`.
- **`.idx`** — entries: `word_str` (UTF-8, NUL-terminated) +
  `word_data_offset` (uint32 BE) + `word_data_size` (uint32 BE), sorted
  byte-wise.
  - **Memory strategy**: load `.idx` into one `ByteArray` (typical 5–30 MB).
    At open, walk it once recording entry-start offsets into an `IntArray`
    (~2 MB for 500k entries) — binary search then compares keys directly
    against the byte array with no string allocation until a hit. The
    opening walk is ~30–100 ms; do it lazily on first lookup with a
    "Preparing dictionary…" state.
  - **Sort-order variance**: most dicts are strcmp-sorted; some old
    conversions are case-insensitively sorted. Fallback: on miss, one linear
    case-insensitive scan (tens of ms over 500k entries from the ByteArray),
    then cache the detected order.
- **`.dict.dz`** (dictzip): gzip-compatible. **v1 strategy**: at import time,
  fully decompress to a plain `.dict` via `GZIPInputStream` — lookups become
  a plain `RandomAccessFile.seek(offset); read(size)`. Costs disk, zero new
  dependencies. Random-access chunk reading is a v2 optimization only if
  disk space becomes a complaint.
- **Entry content types**: without `sametypesequence`, each block is
  `type_char + data` (lowercase = NUL-terminated UTF-8 string, uppercase =
  length-prefixed binary). v1 renders `m`/`l`/`t` (and `g`/`y`) as plain
  text, `h` via basic HTML→text (strip scripts/styles), `x` (XDXF)
  tag-stripped to text; ignores media types. The parser is table-driven so
  adding types is one line each. Note: many GCIDE/Wiktionary conversions are
  `h`/`x`, so HTML handling is not optional.
- **`.syn`** — `synonym_str\0 + uint32 BE index` into `.idx`; usually
  small; parsed to a map at open when present. This is where inflected
  forms live in good dictionaries.
- **Normalization**: NFC-normalize queries (`java.text.Normalizer`); the
  pipeline also retries the NFD form on total miss — this matters for
  Bangla conjuncts, where decomposed forms abound.

### 2.3 Dictionary sources

- **Sideload**: `dictionary/DictionaryImport.kt` — accepts the four-file set
  or a single `.zip` bundle, validates (`.ifo` parses, counts match,
  `.idx`/`.dict` present), gunzips `.dz`, stores under
  `filesDir/dictionaries/<sanitized-bookname>/`. The SAF file picker +
  manage/delete UI ships with M3; the import core is pure JVM and covered by
  unit tests.
- **Bundled starter**: `assets/dictionaries/starter/` — compact set, top
  ~15–25k English headwords, one-line `m`-type definitions, ≤4 MB total.
  Derived from **GCIDE** (GPL, same license as the app) via
  `scripts/generate_starter_dictionary.py`, which is committed for
  reproducibility and writes LICENSE/NOTICE alongside the output. Seeded to
  `filesDir` on first run exactly like the existing
  `prepareTessData()`-style flow. Auto-active until the user imports their
  own set; the engine is language-agnostic, so any sideloaded set
  (including English↔Bangla pairs from the FreeDict/Wiktionary ecosystem —
  user's responsibility; verify licenses before ever curating a download
  list) just works.

### 2.4 Result UI (hybrid)

- `ui/DictionaryCard.kt` — small Compose card anchored at the tapped word's
  bounds (the overlay already has those coordinates), ~60% max width,
  internally scrollable, outside-tap dismiss, expand affordance.
- `ui/DictionarySheet.kt` — full Material 3 bottom sheet, same pattern as
  `QrCodeResultSheet`: headword, bookname, phonetics if the dict has them,
  definitions grouped by part of speech when parseable.

## 3. Read Aloud action (M4 system engine · M5 neural engine)

`tts/SpeechEngine.kt` interface with a fallback stack, selectable in
settings:

1. **SystemTtsEngine** — Android `TextToSpeech`. Zero APK cost; language
   follows OCR language; rate/pitch exposed. On de-googled ROMs it may be
   absent — check `getEngines()` and deep-link to system TTS settings when
   empty.
2. **NeuralSpeechEngine** — recommended core: **sherpa-onnx** (Apache-2.0,
   official prebuilt Android packages, JNI, fully offline; runs
   VITS/Matcha/Kokoro-class models; MeloTTS/MMS-style exported voices can
   also run as ONNX under it). Voice models (~20–100 MB) sideload via SAF
   exactly like traineddata/dictionaries — same import pattern;
   `TtsPreferences` manages installed voices. Native libs add ~5–15 MB per
   ABI; this repo already does ABI splits (`arm64-v8a`, `armeabi-v7a`).
3. Optional tiny fallback later: an eSpeak-ng port (GPLv3, fits the license).

**Playback UX**: floating pill controller (play/pause/stop + rate 0.5–2x),
auto-stops when the overlay dismisses or the service dies. Foreground
service with `mediaPlayback` type for lockscreen buttons if wanted. v1.5
stretch, since word bounds exist: per-word karaoke highlight driven by
`setOnUtteranceProgressListener`.

## 4. Full-Unicode copy audit (M6)

1. Copy path must be `ClipboardManager.setPrimaryClip(
   ClipData.newPlainText(...))` with the raw Tesseract string — audit for
   any ASCII-only filter or punctuation regex in the copy chain.
2. **Multi-language OCR**: `TessBaseAPI.init(path, "eng+ben")` is supported —
   change the language selection from single string to multi-select, pass
   the `+`-joined value. Keep the tiled parallel passes.
3. Bangla quality: recommend `ben.traineddata` from **tessdata_best** in OCR
   settings copy; add a "2x upscale before OCR" toggle for non-Latin scripts
   (complex conjuncts degrade badly at small sizes).
4. Scripts without spaces (Thai/Japanese): word segmentation is line-based
   there; `TextNode` line grouping already handles this — just don't
   assume spaces in the chips row.
5. Test matrix: eng, ben, hin, CJK, RTL Arabic (chip row direction),
   astral-plane emoji in copied strings.

## 5. Settings overview

| Screen | Toggles |
| --- | --- |
| ActionsSettingsScreen (M1) | per-action enable (registry-generated), incl. web engines |
| DictionarySettingsScreen (M3) | chip on/off · active dictionary · import/manage (delete) · auto-lookup single word · speaker button on card · web fallback when not found (default off) |
| TtsSettingsScreen (M4) | chip on/off · engine (System / Neural / auto) · voice model import/manage · rate/pitch · highlight spoken words (v1.5) |

## 6. File map (repo-relative)

```
app/src/main/java/com/akslabs/circletosearch/data/CircleAction.kt           (M1)
app/src/main/java/com/akslabs/circletosearch/data/ActionRegistry.kt         (M1)
app/src/main/java/com/akslabs/circletosearch/utils/ActionPreferences.kt     (M1)
app/src/main/java/com/akslabs/circletosearch/ui/ActionsSettingsScreen.kt    (M1)
app/src/main/java/com/akslabs/circletosearch/dictionary/StarDictDictionary.kt    (M2)
app/src/main/java/com/akslabs/circletosearch/dictionary/DictionaryRepository.kt  (M2)
app/src/main/java/com/akslabs/circletosearch/dictionary/DictionaryImport.kt      (M2)
app/src/main/java/com/akslabs/circletosearch/dictionary/BundledStarter.kt        (M2)
app/src/main/java/com/akslabs/circletosearch/utils/DictionaryPreferences.kt      (M2)
app/src/test/java/com/akslabs/circletosearch/dictionary/*                       (M2 tests)
scripts/generate_starter_dictionary.py                                          (M2)
app/src/main/java/com/akslabs/circletosearch/tts/SpeechEngine.kt           (M4/M5)
app/src/main/java/com/akslabs/circletosearch/tts/NeuralSpeechEngine.kt     (M5)
app/src/main/java/com/akslabs/circletosearch/tts/PlaybackController.kt     (M4)
app/src/main/java/com/akslabs/circletosearch/ui/DictionaryCard.kt         (M3)
app/src/main/java/com/akslabs/circletosearch/ui/DictionarySheet.kt         (M3)
app/src/main/java/com/akslabs/circletosearch/ui/WordChipsRow.kt            (M3)
app/src/main/java/com/akslabs/circletosearch/ui/DictionarySettingsScreen.kt (M3)
app/src/main/java/com/akslabs/circletosearch/ui/PlaybackPill.kt            (M4)
app/src/main/java/com/akslabs/circletosearch/ui/TtsSettingsScreen.kt       (M4)
app/src/main/assets/dictionaries/starter/   (generated — see scripts/generate_starter_dictionary.py)
```

Files meaningfully edited for M1 (complete list):
`ui/CircleToSearchScreen.kt` (tab filter + settings routing),
`ui/SettingsScreen.kt` (Actions entry row + callback with default value),
`app/src/main/res/values/strings.xml` (new strings only).

Conventions for new code: GPLv3 header like every other file; prefs classes
mirror `UIPreferences`; JVM tests (junit 4.13.2) run via `./gradlew test`;
gson is available for preference serialization.

## 7. Milestones

| # | Scope | Branch |
| --- | --- | --- |
| M1 | ActionRegistry + ActionPreferences + ActionsSettingsScreen; pure refactor, zero behavior change with defaults | `feature/action-registry` |
| M2 | StarDict parser + repository + import + bundled-starter seeder; JVM unit tests with tiny synthetic fixtures (10 entries) covering exact/ci/syn/lemma/malformed cases | `feature/stardict-dictionary` |
| M3 | Dictionary chip flow + card/sheet + word chips + import/manage UI | TBD |
| M4 | TTS system engine + playback pill + settings | TBD |
| M5 | sherpa-onnx neural engine + voice model import | TBD |
| M6 | Unicode copy audit (multi-lang init, upscale toggle, test matrix) | TBD |

## 8. Risks

- `.idx` sort variance — mitigated by the case-insensitive fallback scan.
- 30 MB RAM ceiling for very large dicts — compact mmap mode is v2.
- sherpa-onnx ABI size — covered by existing ABI splits.
- GPL notices for bundled GCIDE data — generator emits LICENSE/NOTICE.
- TTS lifecycle vs accessibility service teardown — stop/synthesize guards
  in M4/M5.

## 9. Open questions

- **TTS engine identity**: a TTS project referred to as "marmalade" could
  not be verified; the TTS engine interface is kept pluggable so any small
  ONNX voice model slots in (MeloTTS / MMS-style exports / VITS checkpoints
  are the candidate classes). Pin the spec to exact projects once links are
  provided.
- Bundled starter asset: generated by `scripts/generate_starter_dictionary.py`
  from a local GCIDE clone (maintainer step) rather than committed blind;
  exact headword budget (15k vs 25k) to be tuned by size on first run.
- dictzip random-access chunk reading — defer until disk space complaints.
