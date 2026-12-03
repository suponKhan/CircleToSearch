# Module Chip System — Developer Guide (Chip System v2)

This guide documents the chip architecture that landed with
`feature/chip-system` (wave 1) and `feature/text-intelligence` (wave 2).
The full roadmap (waves 1-6, M7-M20) lives in [MODULE_CHIP_SYSTEM.md](MODULE_CHIP_SYSTEM.md);
the original action spec is in PR #1 (`docs/circle-actions-spec`).

## 1. What a chip is

A **chip** is the executable counterpart of an M1 `CircleAction`. M1 defined
*what* appears in the overlay and settings (id, label, icon, group,
capabilities); chips define *what actually runs*:

```
CircleAction (M1, data/)               Chip (v2, chip/)
+------------------------+            +--------------------------------+
| id, labelRes, icon,    |<-----------| id (same string), tier, run()  |
| group, capabilities    |            |      -> Flow<ChipEvent>        |
+------------------------+            +--------------------------------+
         ^                                            ^
         | ChipAction adapter                         | ChipRegistry
         +-------------- ActionRegistry --------------+
```

Core files:

| File | Contents |
| --- | --- |
| `chip/Chip.kt` | `Chip` interface + `ChipTier` privacy ladder (`OFFLINE`, `DEVICE_MODEL`, `SYSTEM_AI`, `CLOUD_OPT_IN`) |
| `chip/ChipPayload.kt` | Typed results: `Text` (with segments + raw OCR nodes), `Ocr`, `Definition`, `Entities` (wave 2), `Codes` + `textOrNull` accessor |
| `chip/ChipContext.kt` | Inputs: `appContext`, `screenshot`, `selectionBounds`, `payload` from the previous step, string-keyed `params` |
| `chip/ChipEvent.kt` | `Progress`, `Status`, `SpeakRange` (karaoke highlight), terminal `Completed` / `Failed`, `ChipError` codes |
| `chip/ChipRegistry.kt` | Ordered chip list + `ChipAction` adapter into the M1 settings sheet |
| `chip/ChipPipeline.kt` | `ChipPipeline.run(ids, ctx)` chains chips; `ChipRunner.execute` for one-shot use |
| `chip/text/*.kt` | Wave 2 engines: `EntityExtractor`, `UnitConverter`, `Transliterator`, `ExtractiveSummarizer` (all pure JVM, all unit-tested) |
| `scripts/chip_catalog.py` | Generates/validates `app/src/main/assets/chip_catalog.json` — the future Chip Store data source |

### Execution contract (must-know for every chip)

1. `run(ctx)` returns a **cold** flow — nothing runs until collected.
2. Emit zero or more `Progress` / `Status` / `SpeakRange` events, then
   **exactly one** `Completed` or `Failed`, then close the flow.
3. Set `ChipError.userMessageRes` so any host can show a localised message.
4. Honour cancellation: release OCR/TTS/model resources when the collector goes away.
5. Never escalate your `tier`; never touch the network from an `OFFLINE` chip.

## 2. Shipped chips

| Chip | id | Wave | Tier | What it does |
| --- | --- | --- | --- | --- |
| `OcrExtractChip` | `ocr.extract` | 1 | On-device | OCR Studio: tiled Tesseract pass, emits clean text + per-line segments + raw nodes |
| `ReadAloudChip` | `tts.read` | 1 | On-device | On-device TTS, streams `SpeakRange` per sentence, OCR fallback, pause/resume/stop |
| `CopyCleanChip` | `copy.text` | 1 | On-device | M6 unicode audit (`TextSanitizer`) then clipboard (`copy.sanitize=false` opts out) |
| `QrScanChip` | `qr.scan` | 1 | On-device | Multi-resolution zxing scan, same results the QR sheet renders |
| `DictionaryLookupChip` | `dict.lookup` | 1 | On-device | Word resolution (param -> payload -> OCR) via the `DictionaryProvider` bridge |
| `EntityGrabberChip` | `text.entities` | 2 | On-device | Phones/emails/URLs/tracking numbers/checksummed IBANs/dates -> typed `Entities` payload |
| `UnitConvertChip` | `text.convert` | 2 | On-device | kg/mi/F/mph-style unit math; currency only through manual `convert.rates` param |
| `TransliterateChip` | `text.translit` | 2 | On-device | Bangla <-> Banglish, direction auto-detected or pinned via `translit.direction` |
| `SummarizeChip` | `text.summarize` | 2 | On-device | Extractive TextRank summary, sentences kept verbatim in original order |
| `PronounceChip` | `tts.word` | 2 | On-device | Single-word speak with dictionary phonetics, `tts.word.repeats` loop for practice |

The M1 placeholder objects (`DictionaryAction`, `ReadAloudAction`,
`CopyTextAction`, `QrScanAction`) were removed. Their ids and preference keys
live on unchanged, so existing toggles keep working.

## 3. Writing a new chip (checklist)

1. Create `chip/modules/MyChip.kt` implementing `Chip`.
2. Use `flow { }` for CPU work; `callbackFlow { }` for callback APIs
   (engines, listeners). Keep heavy work off the collector thread with
   `flowOn(Dispatchers.Default)` or internal `withContext`.
3. Emit `Failed(ChipError(code, userMessageRes))` for every dead end.
4. Add label/description strings (a dedicated `values/chip_strings.xml`
   keeps the main strings.xml untouched).
5. Register in `ChipRegistry.all` — the settings sheet, preference keys and
   pipelines pick it up automatically. No UI code changes required.
6. Add one `META` entry in `scripts/chip_catalog.py` and regenerate the
   catalog (`python3 scripts/chip_catalog.py`) — `python3
   scripts/chip_catalog.py --check` fails otherwise (run it before
   pushing; it is wired as a CI step in `.github/workflows/ci.yml`).
7. If the chip consumes text, read `ctx.payload.textOrNull` first and fall
   back to OCR only when needed (keeps pipelines single-pass).
8. Put pure logic in `chip/text/` (or a sibling engine package) as an
   Android-free object, then unit-test it on the JVM. The chip file should
   stay a thin adapter: resolve input -> run engine -> emit events.

Minimal example:

```kotlin
class UpperCaseChip : Chip {
    override val id = "text.upper"
    override val labelRes = R.string.action_upper_label
    override val descriptionRes = R.string.action_upper_desc
    override val icon = Icons.Default.TextFields
    override val group = ActionGroup.TEXT_ACTIONS
    override val tier = ChipTier.OFFLINE
    override val capabilities = setOf(Capability.SCREENSHOT)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = flow {
        val text = ctx.payload.textOrNull
            ?: ctx.screenshot?.let { bitmap ->
                TesseractEngine.extractText(ctx.appContext, bitmap)
                    .joinToString("\n") { it.fullText }
            }.orEmpty()
        if (text.isBlank()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.copy_error_no_text)))
            return@flow
        }
        emit(ChipEvent.Completed(ChipPayload.Text(text.uppercase(), ChipPayload.Text.Origin.PIPELINE)))
    }.flowOn(Dispatchers.Default)
}
```

## 4. Pipelines

```kotlin
val events: Flow<ChipEvent> = ChipPipeline.run(
    ChipPipeline.READ_ALOUD_PIPELINE,           // ["ocr.extract", "tts.read"]
    ChipContext(appContext = context, screenshot = bitmap)
)
```

Each chip receives a `ChipContext` whose payload is the `Completed` payload
of the previous chip; progress/status/highlight events of every step are
forwarded, so one collector can drive one progress indicator for the whole
chain. A failed step short-circuits the pipeline. Cancelling the collector
cancels the running chip and releases its engine.

Wave 2 example — every text chip consumes `textOrNull`, so chains compose
without glue code:

```text
circle -> [ocr.extract] -> [text.summarize] -> [tts.read]      "read me the summary"
circle -> [ocr.extract] -> [dict.lookup]   -> [tts.word]       "look up & say"
circle -> [ocr.extract] -> [text.translit] -> [copy.text]      "transliterate & copy"
```

## 5. Dictionary backend bridge (M2 -> chip)

`dict.lookup` (and `tts.word`'s phonetic hint) never touches StarDict
classes directly. Register a provider once at app start (e.g.
`MainActivity.onCreate`):

```kotlin
DictionaryRegistry.register(object : DictionaryProvider {
    override val label = "StarDict"
    override suspend fun lookup(word: String): DictionaryEntry? =
        starDictEngine.lookup(word)?.let {
            DictionaryEntry(term = it.word, phonetic = it.phonetic, meanings = it.definitions)
        }
})
```

After PR #3 (M2) merges, this one registration lights both chips up.
Multiple backends: keep one provider that fans out internally.

## 6. Overlay integration (Read Aloud)

The self-contained UI ships as `chip/ui/ReadAloudBar.kt` +
`chip/ui/ReadAloudOverlayController.kt` (classic-View bar: play/pause,
replay, current sentence, stop). To hook it into the overlay bottom bar
(M4 UX), paste into `CircleToSearchScreen.kt`:

```kotlin
// state, next to isCopyMode:
var showReadAloudBar by remember { mutableStateOf(false) }

// ROW 2 of the bottom bar, next to Copy Text:
BottomBarButton(stringResource(R.string.action_read_aloud_label), { Icon(Icons.Default.RecordVoiceOver, null) }) {
    showReadAloudBar = true
}

// after the copy-mode AndroidView block:
if (showReadAloudBar) {
    ReadAloudBar(
        bitmap = selectedBitmap ?: screenshot,
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .padding(24.dp),
        onFinished = { showReadAloudBar = false }
    )
}
```

with imports `com.akslabs.circletosearch.chip.ui.ReadAloudBar` and
`androidx.compose.material.icons.filled.RecordVoiceOver`. Optional gating by
the settings toggle: `actionPreferences.isEnabled(...)`. The M5 polish step
(screenshot punch-out karaoke highlight) reuses the same `SpeakRange` events.

## 7. Settings integration (automatic)

`ActionRegistry.all` = web engines + `ChipRegistry.actions`. New chips only
need to be appended to `ChipRegistry.all`; `ActionsSettingsScreen` and
`ActionPreferences` pick them up with zero changes. Chip rows display their
privacy tier, e.g. "Look up a circled word ... - On-device".

## 8. Testing notes

- Chips are plain Kotlin + framework calls — unit-test `TextSplitter`,
  `TextSanitizer`, the wave 2 engines (`EntityExtractor`, `UnitConverter`,
  `Transliterator`, `ExtractiveSummarizer`) and payload threading
  (`ChipPipeline`) without a device. All engine tests are pure JVM
  (`app/src/test/.../chip/text/`).
- `ChipRegistryContractTest` (pure JVM) pins the registry contract: unique
  dotted ids, complete metadata, wave composition, adapter mirroring.
  Chips are constructed there, so chip constructors must stay free of
  Android framework calls.
- `scripts/chip_catalog.py --check` fails loudly when the catalog JSON
  drifts from `ChipRegistry.kt` (regenerate with the same script); it is
  wired as the "Validate chip catalog" CI step.
- `TtsSpeaker` needs an emulator/device with a TTS engine.
- `ReadAloudOverlayController` builds classic Views — smoke-test via
  `ReadAloudBar` inside a `createComposeRule()` or a plain Activity.

## 9. What lands next (per MODULE_CHIP_SYSTEM.md)

- Wave 2 leftovers: `i18n.translate` (ML Kit on-device decision pending),
  `text.flashcards` (Anki `.apkg` export)
- Wave 3: Ask AI chip + `AiProvider` bridge (FreeLLMAPI-Android localhost preset), auto-chip router
- Wave 4: local SLM (MediaPipe / llama.cpp) + Model Manager, Android AICore chip
- Wave 5: cloud BYOK providers, per-app chip profiles
- Wave 6: Tasker/webhook automation chips, chip shortcuts
- Wave 7: plugin SDK + chip store, Wear OS remote chips

Each wave appends to `ChipRegistry.all` and (optionally) introduces its own
`*Provider` bridge like `DictionaryProvider` — the core contracts stay
frozen.
