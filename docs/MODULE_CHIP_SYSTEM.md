# Module Chip System — Master Plan (the suponKhan era)

> Owner / maintainer: **@suponKhan**
> Status: **Living document** — the single source of truth for the app's modular future.
> Companion spec: [`docs/circle_actions_spec.md`](circle_actions_spec.md) pins M1–M6 (registry, dictionary, TTS, copy audit). This document extends that work into the full platform vision: **M7 and beyond** — the Module Chip System, the AI tier stack, and the complete chip catalog.

---

## 0. Project ownership & direction (rebrand)

Starting now, this repository — `suponKhan/CircleToSearch` — is the **primary upstream of development**. Every future release, tag and APK ships from here, under this account.

**What this means in practice**

| Area | Decision |
| --- | --- |
| Canonical repo | `suponKhan/CircleToSearch` — all branches, PRs, issues and releases live here |
| Upstream credit | AKS-Labs remains credited as the original author (GPLv3 obligation and plain decency). The LICENSE, file headers and the README keep the notice. |
| Fork detachment | GitHub only fully detaches a fork via a [support ticket](https://support.github.com/request) ("please detach this fork"). Until then the repo behaves like a normal repo for our purposes — we never sync back upstream. |
| Versioning | New era starts at **2.0.0**. Pre-releases `2.0.0-beta.N`. M-series features land as minors (2.1, 2.2 …). |
| Release channels | GitHub Releases (APKs, ABI splits) → IzzyOnDroid submission → F-Droid metadata via the existing `fastlane/` tree. Play/F-Droid listings of the original app are upstream's, not ours. |
| Roadmap | This document. Features enter through PRs referencing milestone issues. |
| CI | Existing GitHub Actions workflow (ABI-split APKs, arm64-v8a + armeabi-v7a) stays; extended per §8. |

**Maintainer defaults**: English + **Bangla (bn)** as first-class locales, de-Googled devices as a primary target, offline-first as a hard rule, GPL-3.0 kept for the whole project.

---

## 1. Vision — from "Circle to Search" to "Circle to Do Anything"

Today: circle something on screen → reverse image search on an engine.

Tomorrow: circle anything → **understand it** (OCR, dictionary, translation, vision) → **think about it** (on-device or opt-in AI) → **act on it** (search, speak, copy, convert, automate) — all through **composable chips**, most of them fully offline, every one of them honest about where your data goes.

Design tenets (non-negotiable):

1. **Local-first.** A chip must work with airplane mode on unless it is explicitly a cloud chip.
2. **Privacy tier labels.** Every chip displays where data goes (§3). No silent network calls, ever.
3. **One file, one chip.** Adding a chip = one Kotlin file + one registry line (M1 pattern, kept forever).
4. **Composable.** Chips declare typed inputs/outputs so they can chain (OCR → Translate → Speak) without glue code.
5. **Honest about resources.** Model packs show size/RAM before download; chips idle-unload; no polling.
6. **Cheap phones first.** armeabi-v7a, 2–3 GB RAM devices are in the support matrix, not an afterthought.
7. **De-Googled friendly.** No Play Services requirement anywhere in the core; system AI is a bonus tier, never a dependency.

---

## 2. Architecture — from `CircleAction` (M1) to the Chip System (v2)

### 2.1 What exists today (delivered in M1, PR #2)

- `CircleAction` interface: `id`, labels, icon, `group`, `capabilities: Set<Capability>` (`SCREENSHOT`, `OCR_WORD_BOUNDS`)
- `ActionRegistry` — ordered list; `ActionPreferences` — per-id toggles; `ActionsSettingsScreen` — generated settings UI
- Web engines are live through it; Dictionary / Read Aloud / Copy / QR registered as "Coming soon"

This is a **declarative registry**: actions describe themselves but don't yet execute themselves. That was the right M1 scope — and it is the foundation the chip system extends, not replaces.

### 2.2 The gap v2 closes

| Missing today | v2 answer |
| --- | --- |
| Actions can't run — dispatch is hardcoded per feature | Execution contract: `suspend fun Chip.run(ctx: ChipContext): Flow<ChipEvent>` |
| No typed payloads — OCR text, bitmaps, QR blobs flow ad-hoc | `ChipPayload` type system with sockets (§2.3) |
| No composition — features can't chain | Pipelines: typed output → input matching (§2.5) |
| No progress / cancellation for long work (models, TTS) | `ChipContext` carries progress reporter + cancellation token |
| No resource metadata (RAM, size, privacy) | Chip metadata used by settings, store UI and guards |
| Result UI per feature is bespoke | `ChipResultCard` composable contract — results render in a shared rail |

### 2.3 The v2 contract (sketch — final signatures settled in the M7 PR)

```kotlin
// chip/ChipPayload.kt — the typed sockets
sealed interface ChipPayload {
    data class Pixels(val bitmap: Bitmap, val cropRect: Rect) : ChipPayload
    data class Words(val nodes: List<TextNode>, val fullText: String) : ChipPayload // reuses OCR TextNode + bounds
    data class Text(val value: String, val lang: String? = null) : ChipPayload
    data class QrData(val raw: String, val type: QrType) : ChipPayload
    data class ColorValue(val hex: String, val rgb: IntArray) : ChipPayload
    data class AiAnswer(val text: String, val model: String, val tier: PrivacyTier) : ChipPayload
    data class Card(val composable: @Composable () -> Unit) : ChipPayload // escape hatch for rich results
}

enum class PrivacyTier { OFFLINE, DEVICE_MODEL, SYSTEM_AI, CLOUD_OPT_IN }

// chip/Chip.kt — one file per chip, same feel as CircleAction
interface Chip {
    val id: String                    // "ocr.extract", "tts.read", "ai.ask", "web.google" …
    val labelRes: Int
    val descriptionRes: Int
    val icon: ImageVector
    val group: ActionGroup            // reused from M1 so settings keep working
    val capabilities: Set<Capability> // reused from M1

    // v2 additions
    val privacyTier: PrivacyTier
    val inputTypes: Set<KClass<out ChipPayload>>   // what it consumes
    val outputTypes: Set<KClass<out ChipPayload>>  // what it produces
    val minRamMb: Int get() = 0
    val configScreen: (@Composable () -> Unit)? get() = null

    suspend fun run(ctx: ChipContext): Flow<ChipEvent>
}

sealed interface ChipEvent {
    data class Progress(val fraction: Float, val labelRes: Int? = null) : ChipEvent
    data class Result(val payload: ChipPayload) : ChipEvent
    data class Error(val throwable: Throwable, val friendlyMessageRes: Int? = null) : ChipEvent
}

// chip/ChipContext.kt — everything a chip may need, nothing more
class ChipContext(
    val selection: ChipPayload?,          // pixels or words, depending on trigger
    val screenContext: ScreenContext?,    // foreground app id, optional surrounding text (opt-in pref)
    val preferences: ChipPreferences,     // per-chip settings accessor
    val progress: (ChipEvent.Progress) -> Unit,
    val cancelled: () -> Boolean,
)
```

**Compat rule:** `CircleAction` stays exactly as merged in M1. Every existing action either becomes a `Chip` directly (Dictionary, Read Aloud, Copy, QR were always meant to run) or wraps in a two-line adapter (`WebSearchAction` → `WebSearchChip` that reuses the upload/URL pipeline untouched). Settings, preference keys and the M1 UI do not change.

### 2.4 Registry v2 & discovery

- Keep the hand-written `ActionRegistry.all` through M3–M6 (zero magic, reviewable).
- At M7, introduce KSP annotation `@Chip(id = "ai.ask")` on implementation classes; a small processor generates the same registry list. Human review of the generated file in PRs keeps the "one registry line" convention visible.
- Metadata drives everything downstream: settings toggles (M1 UI, unchanged), chip-bar ordering, the Model Manager (M11), and the in-app Chip Store catalog (M20).

### 2.5 Pipelines (chains) — the multi-usage engine

Chains are the app's biggest differentiator over every competitor:

```text
circle → [ocr.extract] → Words → [i18n.translate (ben)] → Text → [tts.read] → Audio
```

- A chain is just a saved list of chip ids; the runner connects socket types automatically and reports mismatch as a friendly toast ("Translate produces text — Speak needs text ✓" / "QR chip can't follow Translate ✗").
- Users compose chains in a drag-and-drop **Chain Composer** (M15) and save them as *custom chips* that appear in the same chip bar with their own icon.
- Built-in starter chains shipped by default (all toggleable):
  - **Read Aloud+** = OCR → Speak (the requested "OCR with local TTS" module, generalized)
  - **Look Up & Say** = OCR single word → Dictionary → Speak pronunciation
  - **Translate & Copy** = OCR → Translate → clipboard
  - **Explain** = OCR → Ask AI with prompt preset "explain simply"

### 2.6 Gradle layout (phased — no big-bang refactor)

```text
Phase 1 (M1–M6, now):   single :app module (current state — keep shipping features)
Phase 2 (M7):           extract :chip-api  (pure Kotlin + Compose annotations)
Phase 3 (M8+):          :chips:ocr, :chips:tts, :chips:dict, :chips:ai-local, :chips:ai-cloud,
                        :chips:vision, :chips:i18n, :chips:automation — :app depends on api + chips
Phase 4 (M20+, only if needed): third-party chips as separate APKs over AIDL (Plugin SDK)
```

Each phase is a mechanical refactor PR with a green build and no behavior change — small, reviewable, revertible.

---

## 3. Privacy & AI tiering — the spine of the whole system

Every chip declares one tier; the tier is visible on the chip (small badge), in settings, and in the store:

| Tier | Meaning | Examples | Network? |
| --- | --- | --- | --- |
| **0 — OFFLINE** | Deterministic, no models | Copy, QR scan, color picker, share | Never |
| **1 — DEVICE MODEL** | On-device model pack the user downloaded | Tesseract OCR, StarDict, sherpa-onnx TTS, ML Kit translate, local SLM | Never (download only, user-initiated, Wi-Fi pref) |
| **2 — SYSTEM AI** | OS-provided AI when present | AICore / Gemini Nano (Pixel 8+/S24+) | Per OS policy |
| **3 — CLOUD OPT-IN** | User-configured endpoint + key | Ask AI via FreeLLMAPI router, OpenAI-compatible BYOK, LibreTranslate | Only when user picks this chip |

Rules:

1. Default chip suggestions always prefer the **lowest** tier available.
2. Tier-3 chips stay disabled until the user explicitly configures an endpoint (no hardcoded keys, no bundled accounts, no telemetry).
3. The overlay shows a colored dot on cloud chips — gray/green/blue/amber for tiers 0–3.
4. Any bug that makes a tier-0/1 chip touch the network is a **release blocker**.

---

## 4. The Chip Catalog (extreme brainstorm — the full menu)

Waves group chips by milestone. ★ = user-requested priority. Every entry: id, tier, one-line job.

### Wave 1 — Solidify the core *(M3–M6, already specced in `circle_actions_spec.md`)*

| Chip | id | Tier | Job |
| --- | --- | --- | --- |
| Dictionary | `dict.lookup` | 1 | StarDict offline lookup, anchored card → sheet, word chips (M3) |
| Read Aloud (system) | `tts.read` | 0/1 | Android `TextToSpeech`, playback pill, rate/pitch (M4) |
| Read Aloud (neural) | `tts.neural` | 1 | sherpa-onnx VITS/Matcha voices, sideloaded packs, Bangla-capable (M5) |
| Copy (audited) | `copy.text` | 0 | Full-Unicode copy chain, multi-lang OCR init `eng+ben`, 2x upscale toggle (M6) |
| QR / barcode | `qr.scan` | 0 | Existing flow, + Wi-Fi/vCard/UPI smart actions (M6 stretch) |

### Wave 2 — Text intelligence *(M7–M9)*

| Chip | id | Tier | Job |
| --- | --- | --- | --- |
| ★ **OCR Studio** | `ocr.extract` | 1 | The requested **"OCR only"** module, promoted to a first-class chip: dedicated result view with editable text, per-word boxes overlay, language multi-select, 2x upscale, re-OCR button, copy-all/selection-copy. The engine every text chip sits on. |
| ★ **OCR + local TTS** | `chain.read_aloud` | 1 | The requested **"OCR with local TTS"** as a built-in chain on the M4/M5 engines; adds karaoke word-highlight (word bounds already exist) and background listening (overlay can close). |
| Translate | `i18n.translate` | 1 | ML Kit on-device translation (~50+ langs incl. Bengali), auto-detect from OCR; LibreTranslate as tier-3 alt. |
| Summarize | `text.summarize` | 1→3 | Offline extractive (TextRank-style) summary; "deep summary" routes to Ask AI when enabled. |
| Entity grabber | `text.entities` | 0 | Phone/email/URL/tracking/IBAN/date detection → tappable action chips (dial, mail, open). |
| Unit & currency | `text.convert` | 0/3 | Regex-detects `5 kg`, `100 USD`, `98.6 F` in OCR text; offline unit math; currency via manual rates or BYOK API. |
| Flashcards | `text.flashcards` | 1 | Selection → Q/A cards → Anki `.apkg` export (pairs beautifully with Dictionary definitions). |
| Pronounce | `tts.word` | 1 | Single-word speak with phonetics from the dictionary entry; loop-speak for language learners. |
| Transliterate | `text.translit` | 1 | Bangla ↔ Banglish phonetic helpers for mixed-script users. |

**Status (updated after `feature/text-intelligence`):** shipped as OFFLINE chips — `text.entities`, `text.convert` (manual rates only; the BYOK rate fetcher stays a future tier-3 chip), `text.translit`, `text.summarize` (deterministic extractive; the "deep summary" tier-3 route is future work) and `tts.word`, plus `ocr.extract` and the OCR→TTS chain from PR #4. Still open in this wave: `i18n.translate` (needs the ML Kit dependency decision) and `text.flashcards` (Anki export).

### Wave 3 — AI core *(M10–M13) — the big upgrade*

| Chip | id | Tier | Job |
| --- | --- | --- | --- |
| ★ Ask AI | `ai.ask` | 1/2/3 | Circle → question box prefilled with selection as context; streaming answer in bottom sheet; continue the chat; model = best available on device (local SLM → AICore → user's cloud endpoint). |
| ★ Local SLM runtime | `ai.local` | 1 | On-device small LM via **MediaPipe LLM Inference** (Gemma-class, Qwen2.5-0.5B/1.5B-class) with llama.cpp JNI as alt backend. **Model Manager** screen: catalog, download size, RAM-fit check against the device, quant notes, delete. |
| System AI | `ai.system` | 2 | AICore / Gemini Nano path on supporting ROMs — feature-detected, silently absent elsewhere, zero bytes shipped. |
| ★ Cloud BYOK | `ai.cloud` | 3 | Any OpenAI-compatible endpoint (base URL + key). **First-class preset: the maintainer's own [`FreeLLMAPI` / `freellmapi-android`](https://github.com/suponKhan/freellmapi-android)** — a localhost router that stacks free tiers of dozens of providers behind one `/v1` endpoint. CircleToSearch + FreeLLMAPI-Android running side by side = a full AI assistant on a de-Googled phone with zero paid keys. Flagship maintainer synergy. |
| Prompt presets | `ai.presets` | — | User-defined prompts saved as chips: "Make this formal", "Translate to Bangla & explain", "Solve step-by-step", "Is this scam?" — each appears in the chip bar with its own icon. |
| Auto-chip | `ai.auto` | 1 | On-device router picks the best chip for the selection shape: QR-like → QR chip; one Latin word → dictionary; equation-looking → math lens; other → Ask AI. Makes the default button *smart* on low-end phones without any cloud. |
| Proofread | `ai.proofread` | 1/3 | Grammar/spelling fixes for copied text (offline rule-based first; SLM when installed). |

### Wave 4 — Vision beyond text *(M14–M16)*

| Chip | id | Tier | Job |
| --- | --- | --- | --- |
| Color picker | `viz.color` | 0 | Tap a pixel → hex/RGB/HSL, palette harmonies, copy; designers' favorite. |
| Object lens | `viz.identify` | 1/3 | "What is this?" — on-device classifier packs (plants/products as optional packs), small VLM as premium tier-1 pack, cloud VLM via BYOK. |
| Math lens | `viz.math` | 1 | Equation OCR → deterministic solver core (arithmetic/units/algebra basics) with steps; word problems route to the AI chip. |
| Annotate & redact | `viz.annotate` | 0 | Draw on the crop, black-out regions, then share/save — a privacy-first screenshot tool. |
| Crop-to-PDF | `viz.pdf` | 0 | Multi-crop → one PDF, shareable. |

### Wave 5 — Automation & reach *(M17–M19)*

| Chip | id | Tier | Job |
| --- | --- | --- | --- |
| Webhook | `auto.http` | 3-style gate | POST the payload to a user URL — Home Assistant, n8n, your own server. Network is the payload's purpose; gated with an explicit user URL. |
| Tasker / Termux | `auto.tasker` | 0 | Broadcast intents to Tasker events, Termux:API commands. |
| Per-app profiles | `auto.profiles` | 0 | The accessibility service already knows the foreground app → auto-run chip X in app Y (Play Books → Read Aloud; camera app → color picker). |
| Gesture bindings | `auto.gestures` | 0 | Assign default chips per gesture: circle = Ask AI, lasso = Dictionary, bubble long-press = last chain, double-tap = copy. |
| QS tiles | `auto.tiles` | 0 | One Quick Settings tile per favorite chain — trigger without opening the bubble. |
| Send to PC | `auto.crossdevice` | 0/3 | Push selection/results to desktop: KDE Connect protocol, scrcpy-aware companion, plain HTTP to a LAN endpoint. |

### Wave 6 — Platform *(M20+)*

| Feature | Job |
| --- | --- |
| History library | Room DB of past selections + results, full-text search over past OCR, tags, pin-to-top, local-only. |
| Backup / restore | Export chip configs, chains, presets, engine order to a JSON file. |
| **Plugin SDK v1** | Third-party chips: AIDL-based external APKs (like keyboard apps) + sandboxed **JS chips** (QuickJS) for tinkerers — a chip in 30 lines of JavaScript. Permission prompts per capability. |
| Chip Store UI | In-repo catalog JSON (id, tier, size, author) rendered in-app; model packs show size/RAM before download. No payments, no accounts. |
| Wear OS companion | Trigger a chain from the watch (voice or button), result as notification on phone. |
| i18n & a11y pass | Bangla (bn) strings complete, then Hindi, Arabic (RTL chip bar), TalkBack labels for every chip, contrast audit. |

### Wildcards (parking lot — evolve or die)

Live OCR camera mode (photo of a page → the same chip bar), clipboard watcher chip (process what you copy anywhere), NFC tag → chain trigger, Android Auto read-out for long articles, Tasker *inbound* (Tasker triggers a chain), split-screen compare (two engines side by side), timed bubble (auto-read next page in e-reader apps), community chain sharing (export/import chain JSON).

---

## 5. UI — the chip bar

The overlay's engine tab row generalizes into a horizontally scrollable **chip bar** (the M1 tab row was already 80% of this):

```text
┌──────────────────────────────────────────────────────────┐
│                (dark scrim over the app)                 │
│                                                          │
│            ╭────────────────────────╮                    │
│            │   cropped selection     │                   │
│            ╰────────────────────────╯                    │
│                                                          │
│  (Google)(Bing)(Dict)(Read)(Translate)(Ask AI)(...)      │  ← chip bar
│                                                          │
│  results rail: [dict card] [ai answer] [translate]       │  ← stacked, dismissible
│  speaking... word highlight  [pause] [stop] [1.2x]       │  ← playback pill (M4)
└──────────────────────────────────────────────────────────┘
```

- Chips: reorderable (long-press drag), hideable (M1 toggles), tier badge dot, config on long-press → per-chip settings sheet (M1 pattern).
- Overflow `(...)` opens the full chip grid = the store/catalog entry point.
- Results rail: each chip's `ChipResultCard` stacks vertically; the crop stays visible on top so context is never lost.
- Reachability: chip bar sits bottom-anchored by default; one-handed setting moves it to a bottom sheet.
- All existing behavior preserved: with defaults, the bar looks and behaves like today's engine tab row.

---

## 6. AI implementation deep-dive

### 6.1 Runtime options (decided at the M10 spike, table to be re-verified then)

| Runtime | Size | Min device | License | Notes |
| --- | --- | --- | --- | --- |
| **MediaPipe LLM Inference** | lib ~10–20 MB + model | 4 GB RAM class | Apache-2.0 | First choice: official Android API, GPU delegate, tokenizer included |
| llama.cpp (JNI) | ~5–15 MB/ABI | flexible | MIT | Alt backend for GGUF flexibility; own JNI maintenance |
| ONNX Runtime Mobile | ~10–25 MB/ABI | flexible | MIT | Right choice for custom encoders (summarizer, classifiers) |
| AICore (Gemini Nano) | 0 shipped | flagship only | Google | Tier-2 bonus path, never a dependency |
| sherpa-onnx (TTS) | ~5–15 MB/ABI | API 21+ | Apache-2.0 | Already selected by the M5 spec |

Model shortlist for the Model Manager (sizes to verify at M10 against current releases): Qwen2.5-0.5B/1.5B-Instruct quantized, Gemma-class 2B/3n quantized, tiny summarizer/distiller models. Guardrails: refuse to load a model > 60% of free RAM; auto-unload after 5 min idle; downloads only on the network the user allows (default: Wi-Fi).

### 6.2 Context building for Ask AI

`selection text` + (opt-in) `±N surrounding OCR lines` + `foreground app name` + `user preset prompt` → token-budgeted prompt (hard cap, oldest-context-dropped). Nothing else ever leaves the device unless a tier-3 chip is explicitly invoked.

### 6.3 The FreeLLMAPI synergy (flagship)

The maintainer's [`freellmapi-android`](https://github.com/suponKhan/freellmapi-android) runs an OpenAI-compatible router as an Android foreground service — local loopback `http://127.0.0.1:<port>/v1` with automatic multi-provider failover. Integration plan:

1. `ai.cloud` chip ships a **"FreeLLMAPI (localhost)"** preset: one tap, base URL prefilled, key optional.
2. Chip detects the router's port via its documented discovery convention; health-check on chip run.
3. Result: circle → OCR → *any* frontier model, on a de-Googled phone, no paid API keys, no Google. Two of the maintainer's projects compose into one product story.
4. Fallback UX: if the router isn't running, deep-link to the FreeLLMAPI app / explain in one toast.

---

## 7. Budgets (enforced in code review, measured in CI where possible)

| Metric | Target (mid-range, e.g. 4 GB / Helio G-class) | Target (2 GB / v7a) |
| --- | --- | --- |
| Overlay cold open | < 400 ms | < 700 ms |
| Chip tap → first feedback | < 100 ms (progress at once) | < 150 ms |
| OCR (1 paragraph, eng) | < 1.5 s | < 3.5 s |
| TTS first audio | < 600 ms | < 900 ms |
| Local SLM first token | < 2.5 s (after load) | n/a (guard refuses) |
| APK core download | < 25 MB per ABI | same |
| Model packs | always separate downloads, size shown before | same |
| Battery | zero polling; models idle-unloaded 5 min; no wake locks beyond playback | same |

---

## 8. Testing & CI

- **Chip contract tests** (JVM): every chip — unique id, prefs roundtrip, metadata sanity, socket types resolvable in all shipped chains.
- **Engine tests**: StarDict fixtures (already in M2), OCR fixtures per script (eng/ben/hin/cjk/rtl), TTS engine state machine, wave 2 text engines (entities/units/translit/summarize — shipped).
- **Robolectric**: preferences + settings generation.
- **Screenshot tests**: chip bar states (default, crowded, RTL, dark).
- **CI**: extend the existing workflow — `./gradlew test lint` job on PRs (currently only APK builds), upload test reports, keep the ABI-split artifact job untouched. The chip catalog check (`scripts/chip_catalog.py --check`) is the PR gate for catalog drift.
- **Release gate**: `bench` job on release branches printing the §7 latency table from an instrumented run (device farm optional later).

---

## 9. Release strategy (suponKhan era)

1. `2.0.0` = M1–M6 all merged (the Circle Actions foundation) + rebrand. First release fully owned by this repo.
2. Every wave = a minor (2.1 = Wave 2, 2.2 = Wave 3 core …). Chains/plugins = 3.0 conversation.
3. Changelogs generated from PR titles (`feat(chip):` convention already emerging in this repo's history).
4. Channels: GitHub Releases (arm64 + armeabi-v7a APKs) → **IzzyOnDroid** submission (fastlane metadata exists) → F-Droid (needs build recipe; decide at 2.1).
5. Keep `main` always shippable; feature branches per milestone (`feature/ocr-studio`, `feature/ai-local` …), matching the existing branch naming.

---

## 10. Milestone map

| # | Scope | Status / Branch |
| --- | --- | --- |
| M1 | Action registry + settings | ✅ merged (PR #2) |
| M2 | StarDict parser + import + starter seeder | ✅ merged (PR #3) |
| M3 | Dictionary chip UI + word chips + import/manage | next up |
| M4 | TTS system engine + playback pill + settings | ✅ engine + playback bar (PR #4); overlay pill hook = M5 polish |
| M5 | sherpa-onnx neural TTS + voice import | specced |
| M6 | Unicode copy audit + multi-lang OCR | ✅ copy audit shipped (PR #4); multi-lang OCR init open |
| M7 | **Chip System v2 contract + :chip-api + OCR Studio chip** | ✅ merged (PR #4) — contract lives in `chip/`, Gradle split deferred |
| M8 | OCR + local TTS chain (karaoke) | ✅ shipped (PR #4): `READ_ALOUD_PIPELINE` + `SpeakRange` events; screenshot punch-out highlight remains |
| M9 | Translate + Summarize + Entity grabber | 🔶 partial: summarize / entities / convert / translit / pronounce shipped (`feature/text-intelligence`); translate (ML Kit decision) + flashcards open |
| M10 | AI spike: MediaPipe vs llama.cpp vs AICore + Model Manager skeleton | this doc |
| M11 | Local SLM chip + Model Manager v1 | this doc |
| M12 | Ask AI chip + presets | this doc |
| M13 | Cloud BYOK chip + FreeLLMAPI preset | this doc |
| M14 | AICore tier-2 + Auto-chip router | this doc |
| M15 | Chain Composer + chains as custom chips | this doc |
| M16 | Vision wave (color, math lens, annotate, object lens) | this doc |
| M17 | Automation wave (webhook, Tasker, per-app profiles) | this doc |
| M18 | Gesture bindings + QS tiles + cross-device | this doc |
| M19 | History library + backup/restore | this doc |
| M20 | Plugin SDK v1 (AIDL + JS chips) + Chip Store UI | groundwork: catalog JSON + generator script shipped with wave 2 |

---

## 11. Risks & mitigations

| Risk | Mitigation |
| --- | --- |
| SLM RAM pressure on 2–3 GB devices | Hard RAM-fit guard, model refused above 60% free RAM; low-end profile suggests tier 0–1 chips only |
| Tesseract quality on small text / Bangla conjuncts | 2x upscale toggle (M6), tessdata_best recommendation, tiled passes already exist |
| sherpa-onnx / MediaPipe ABI bloat | Existing ABI splits; native libs only in chip modules, core stays lean |
| Overlay process death during long chips (TTS, SLM) | Foreground service for playback (spec'd M4); chips checkpoint; context re-acquire on relaunch |
| Scope explosion (40+ ideas above) | Waves with explicit milestones; each chip is one PR; nothing merges without settings toggle + tests |
| Upstream divergence pain | We are upstream now — rebase cadence against AKS-Labs is opt-in only, per-feature cherry-picks if ever |
| GPL compliance on bundled data/models | Generator emits LICENSE/NOTICE (M2 pattern); model catalog lists each model's license before download |

---

## 12. Immediate next actions

- [x] Review + merge PR #1 (spec), #2 (M1 registry), #3 (M2 StarDict) — done
- [x] Merge PR #4 (chip system wave 1 + OCR Studio/Read Aloud/Copy/QR/Dictionary chips) — done
- [x] Merge PR #5 (this master plan + README rebrand) — done
- [x] Merge `feature/text-intelligence` (wave 2 text chips: entities / convert / translit / summarize / pronounce)
- [ ] Branch `feature/dictionary-ui` → M3
- [ ] Decide ML Kit dependency for `i18n.translate` (wave 2 leftover)
- [ ] Branch `feature/tts-system` → M4 overlay pill polish (ReadAloudBar hook)
- [ ] Spike PR: `spike/ai-runtimes` — load Qwen-0.5B-class model via MediaPipe on arm64, print TTFT/RAM (M10 evidence)
- [ ] Tracking issues per wave (linked as sub-issues of the master tracking issue)
- [ ] Rebrand sweep: `versionName 2.0.0-beta.1`, fastlane changelogs, tag `v2.0.0-beta.1`, IzzyOnDroid submission after 2.0.0

*Maintained by @suponKhan · PRs welcome · GPL-3.0 · Built on the shoulders of AKS-Labs.*
