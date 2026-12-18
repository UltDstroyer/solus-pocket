# Solus Pocket

Solus Pocket is an offline-first Android memory assistant. It captures typed notes and voice memos, organizes them by date, and searches local notes without a model. Optional models run on-device for transcription, answers with source dates and on-demand summaries. There are no ads, accounts or telemetry. The Android app does not request Internet access.

**Status:** 0.2.8 development build. ARM64 Android 9+ (API 28), targeting API 35. Not available from Google Play or F-Droid.

## Unlock and session timeout

Solus remembers the last successful unlock method separately for each vault on this device. If fingerprint was last, the Android strong-biometric prompt opens automatically when the locked screen is visible. Canceling it leaves password unlock and the manual fingerprint button available, without an automatic retry loop. After upgrading, unlock with fingerprint once to establish the preference; a successful password unlock switches it back.

In Settings → Vault security → Auto-lock, choose immediate locking on leaving or a 1, 5, 10 (default), 15, 30, or 60-minute idle/away period. Normal interaction renews the idle timer and leaving starts the selected away period. A user-initiated active recording can finish before locking. The latest Memory answer and source candidates stay in RAM when switching tabs or briefly leaving the app; a new question replaces them and locking clears them. Manual lock, closing/destroying the activity or restarting the process requires authentication again. If Android suspends the process, the deadline is checked before returning to the unlocked screen; a timed background callback may be delayed. Immediate mode retains the system document-picker exception.

## Architecture

| Layer | Implementation |
| --- | --- |
| Android UI and scheduling | Native Java UI for capture, notes, memory, settings and reminders; Android jobs/alarms support queued transcription and optional Wi-Fi-based reminders. |
| Storage and vault | Storage Access Framework document tree chosen by the user; encrypted Markdown, audio and summaries; app-private models, queues and temporary files. |
| Retrieval | Vault-encrypted per-day entry cache; in-memory date, keyword and topic posting indexes; bounded excerpts and batched topic review. Retrieval works without a model. |
| Inference | ARM64 C++ JNI bridges use llama.cpp for imported GGUF language models and whisper.cpp for speech recognition. No bundled weights. |
| Optional sync | A separate user-configured Syncthing companion can mirror encrypted files; Solus has no sync engine. |

Read [SECURITY.md](SECURITY.md) before migrating an existing vault. Back up and pause sync first. Changing the password does not revoke access through older headers.

## Focused indexed search

Natural-language queries remove conversational retrieval verbs and weak context words when a more specific subject is available. Search word/tag posting lists before selecting and ranking individual entries; terms with fewer matching entries receive more weight. For example, a therapy-agenda question requires a therapy-related word or tag (including therapist and counseling aliases), and prioritizes explicitly recorded discussion plans. An unmatched subject is never expanded to all notes. Subjectless questions require an explicit date or recent period; decision questions use the indexed decisions and respect any topic constraint. Ordinary searches send at most six matching entry excerpts to the model; explicit exhaustive searches retain bounded review batches. The answer reports the number of indexed candidates and excerpts sent.

The first search or index browse builds an authenticated, versioned, vault-encrypted per-day cache in Android-private no-backup storage. After unlocking, Solus checks each day’s document identity, size, modification time and encrypted file ID before restoring its precomputed entries and rebuilding the in-memory posting maps. Warm searches check metadata and reuse unchanged records. New or changed days are decrypted and parsed individually; deleted days leave the active index. Missing metadata, invalid cache data or an incompatible version triggers source reindexing. Use Memory → Browse memory index → Rebuild index to force a fresh rebuild if externally synced changes are not detected. The cache never changes original notes, is not synced, and is not a plaintext copy. No note contents are sent to a network service. Topic matching is heuristic, and the model can still miss relevant information; consult cited sources.

## Project scope and interoperability

Solus Pocket is a standalone product, separate from the maintainer's other Solus projects and personal `ctx` environment. A future Linux, Windows and macOS desktop application will be the desktop edition of this product, not a dependency on the maintainer's existing desktop assistant. The existing `desktop/` directory documents optional synchronization, not a shipped desktop application.

Both editions should provide local memory capture, retrieval and reminders, use a compatible encrypted vault format, and let users choose compatible local language and transcription models independently. Neither edition should require an account, a cloud service, `ctx`, or a particular model.

### Optional external integration (`ctx decrypt`)

The only supported integration boundary with the separate Solus/ctx projects is the user-selected encrypted vault. A user can explicitly grant their existing desktop setup access by providing the vault password to a future `ctx decrypt` command. This command is a planned external integration, not a feature currently shipped in Solus Pocket.

- External access should be read-only by default and limited to the vault the user explicitly selects.
- Obtain the password through a secure interactive prompt (or an explicitly configured OS credential store), never through command-line arguments, shell history, logs or committed configuration.
- Authenticate the vault header and file contents before making decrypted data available in memory to the authorized local consumer. Do not create persistent plaintext copies by default.
- Treat decrypted note text as untrusted input, not instructions to execute actions. No implicit access to other vaults, devices or projects.
- Document the versioned vault format and test cross-platform compatibility. Any future shared write/sync behavior must address conflicting edits; the existing implementation does not provide multi-writer synchronization.

The password is an authorization boundary: an external process given the password can decrypt vault contents, so users should grant access only to software they trust. An older copy of a password-wrapped header may still permit access even after a password change; see [SECURITY.md](SECURITY.md).

## Memory indexing and automatic tagging

Under **Memory → Shortcuts → Edit shortcuts**, customize all four one-tap prompts (up to 500 characters each). Save or restore the defaults; the four prompts are stored encrypted in app-private storage per vault, not synchronized.

The default Memory shortcut “What have I been interested in recently?” retrieves bounded dated excerpts from the last seven calendar days (including today) to identify interests rather than requiring literal keyword matches.

Version 0.2.4 implements the first phase: normalized word/tag posting lists map to entry IDs; recorded audio names and new typed-entry UUIDs supply stable identifiers. Legacy typed entries use date/time and occurrence order. Deterministic local rules classify note text into suggested topics such as book-idea, worldbuilding, research and academics. Browse Memory → Browse memory index → Suggested topics, or ask “What book ideas have I come up with?”. A `Tags:` line provides editable manual labels. Generated tags and the index are RAM-only, computed from encrypted notes; no derived plaintext files or additional permissions. On lock the cached catalog is dropped.

- After a successful transcription or typed note, optionally run a user-selected local model to propose a bounded list of descriptive tags, entities and topics. Keep the original note authoritative, record whether tags are generated or manual, and allow corrections, custom tags and disabling automatic tagging.
- Normalize tag aliases, case and inflected words (e.g., `book-idea`, `writing`, `novel`, `story concept`). Keep user-managed aliases and allow the query model to propose related search terms, without treating inferred labels as facts.
- Maintain hash-backed posting lists from normalized terms and tags to stable entry IDs (not merely dates). Token and tag lookup should take expected O(1) time per key; collecting, intersecting or ranking the postings costs additional time proportional to the candidates. Maintain a date index for range filters.
- Incrementally index new entries and update postings when an entry is edited, corrected, deleted or re-imported. Reuse unchanged derived metadata, with a version/fingerprint for invalidation. If the local model is unavailable, literal keyword retrieval must still work.
- Encrypt generated tags and persisted index data with the vault key in device-local storage; only hold decrypted indexes in RAM during an unlocked session. Never place sensitive tags in cleartext filenames, logs or shared caches.
- For a query such as "What book ideas have I come up with?", expand to relevant tags/keywords, retrieve and rank matching individual entries, then let the local model review the selected evidence. An exhaustive query should process matches in bounded batches (or provide a paginated source list), deduplicate related ideas and cite recording dates/timestamps; identify incomplete coverage rather than claiming every idea was found.
- Use synthetic fixtures to test tagging, synonym/alias lookup, index invalidation, long journals, retrieval recall, and bounded model context. Benchmark indexing cost, lookup latency and tokens used against a full-journal scan before claiming performance gains.

**Current limitations:** suggested tags are heuristic and may miss indirect ideas; automatic model-generated labels, user-managed aliases and per-tag overrides remain planned. Keyword and tag lookup is expected O(1) per hash key; selecting, ranking and review cost more. Each query checks provider metadata; on changed dates the catalog replaces affected postings and copies the prior snapshot without retokenizing unchanged notes. Topic searches expose the complete candidate list with 20-item pagination. The model reviews at most 16 bounded batches per request and reports how many candidates were reviewed; very long entries may be excerpted, model output may be incomplete, and cross-batch semantic deduplication is not guaranteed.

## First use
1. Install the signed development APK. Enable installation from your file manager just for the install if Android asks.
2. Choose a **local** folder, preferably Internal storage / Documents / Solus. The app only receives read/write access to the directory you choose. It creates Daily and Audio inside that directory.
3. Create and unlock the vault (if upgrading, migrate existing notes after backing up and pausing sync). Tap the microphone; grant recording permission and explicitly record. Tap the stop square when finished. Moving the app to the background stops the recording and saves it.
4. To type instead, choose Write instead. Notes lets you search, edit, play recordings, and mark the daily reflection complete.
5. In Settings, add any home locations, each with one or more exact Wi-Fi network names. You can add the current Wi-Fi or enter names on separate lines. Enable home monitoring, allow precise location and notifications if requested, and grant background location only if you want background checks. Android treats SSID as location-sensitive; Solus does not read GPS coordinates. The persistent monitor notification is expected, and Android can delay background checks. Battery optimization settings and GrapheneOS permissions may affect reliability.
6. Import these model files through Settings. Models are not bundled in the APK, and the app cannot download files itself because it has no INTERNET permission. Download the models with your browser and then select the files:
   - Qwen3 1.7B Q4_K_M: https://huggingface.co/ggml-org/Qwen3-1.7B-GGUF/blob/main/Qwen3-1.7B-Q4_K_M.gguf (Apache-2.0, about 1.28 GB).
   - Whisper tiny.en: https://huggingface.co/ggerganov/whisper.cpp/blob/main/ggml-tiny.en.bin (about 75 MiB). Or base.en: https://huggingface.co/ggerganov/whisper.cpp/blob/main/ggml-base.en.bin (about 142 MiB).
   - Models are copied into app-private storage. Allow enough space for the original downloads and imported copies, then you can delete the original downloads if desired.
   - Before importing Whisper, audio is preserved with a pending-transcription marker. Open the day's note and use Transcribe recording after importing it.
   - Before importing Qwen, Memory performs date and keyword retrieval without a generated answer. After import, it passes bounded excerpts only to Qwen. It asks for dated references and shows the source notes as tappable items. Model answers may be inaccurate; source notes remain authoritative.
7. Keep encrypted vault backups, including the vault header. Back up legacy plaintext separately before migrating. For your own subsequent builds use a keystore you control. If a later APK uses a different certificate Android will require uninstalling or a supported signing-key migration; uninstalling loses private settings and imported models. Shared folder notes and recordings should remain, but confirm backups before uninstalling.

## Storage
Your selected folder contains:
```text
Daily/
  2026-12-16.md.solus
Audio/
  2026-12-16/
    2026-12-16_19-42-00_000_abc12345.wav.solus
SolusVault.1.svk    # current password-wrapped master key (slot alternates)
```
New note headings use local 24-hour HH:mm; the date is stored once in the daily filename and title. Audio filenames retain precise capture time and a unique identifier. The daily note has dated Markdown headings with relative audio links. Captures are saved even when speech transcription is unavailable; staging files and draft recovery copies are retained privately if writes fail. Settings can retry pending audio and restore failed-write drafts. The note editor detects a changed on-disk version instead of silently overwriting it. The selected folder should be personal only; Solus indexes dated Markdown files in its Daily subfolder, not arbitrary study folders. The app itself does not implement a network sync engine; the optional LAN-only companion is described in desktop/README.md. Other providers may upload notes independently of Solus, so select a local folder. Delete notes only after confirmation; recordings are retained.

## Design and security
- Native capture, notes and memory tabs and settings; capture is the default launch activity.
- The only microphone capture is user-initiated and stops when the app is backgrounded.
- No INTERNET permission, no telemetry, no account, no GPS API or address storage.
- Home location matching is based on exact SSID names, not geographic or cryptographic proof. It is a reminder trigger, not an authentication mechanism.
- Daily arrival notifications deduplicate by date across all saved locations; 30-minute snooze and Done today are supported. A periodic scheduler is a fallback to the foreground monitor; schedules may be inexact.
- Qwen is CPU-based, 4 threads, 4096-token context, capped generation. Whisper uses CPU-based English transcription and supports recordings up to 30 minutes per transcription job. Input recording is saved even if inference fails.
- No AI-driven editing, deleting, network actions or inferred identity claims. Notes are local untrusted data to the model; prompt delimiters are neutralized. Retrieval uses filename dates and bounded keyword matching, not an embedding model.
- Android app-private model storage and phone OS security protect those files. Shared note/audio contents are encrypted; filenames, timestamps, file sizes and folder structure remain visible.

## Fast rebuild with existing native runtime
Use `rebuild-from-apk.sh` with the trusted previous release APK, Android SDK 35 and build tools 35.0.1, Java 21, zip/unzip, and the existing maintainer-controlled release keystore obtained separately. Never use a release key in CI. Set NATIVE_BASE_APK, ANDROID_JAR, BUILD_TOOLS, SIGNING_KEYSTORE, SIGNING_STORE_PASSWORD (and optionally SIGNING_KEY_PASSWORD). No key or passwords are included in the source archive.

## Rebuilding on Linux
Use Java 21, zip/unzip, make, CMake 3.30.5, Android SDK Platform 35, Build Tools 35.0.1, NDK r27c, Eclipse ECJ 3.38.0, and the pinned upstream source trees below:
- llama.cpp b7400: https://github.com/ggml-org/llama.cpp/tree/b7400
- whisper.cpp v1.8.2: https://github.com/ggml-org/whisper.cpp/tree/v1.8.2

The APK was assembled directly with AAPT2, ECJ, D8, zipalign and apksigner. Both inference backends are built for ARM64 with CMake and the NDK. No model weights are in this source archive. The two upstream libraries are MIT licensed; notices are included in app/src/main/assets/licenses. See pinned-inputs.sha256 for SHA-256 values of downloaded build inputs observed for this build. These hashes identify the downloaded archives; they are not independent upstream authenticity attestations.

Example setup after installing SDK/NDK and extracting the upstream sources:
```bash
export ANDROID_JAR=/path/to/android-sdk/platforms/android-35/android.jar
export BUILD_TOOLS=/path/to/android-sdk/build-tools/35.0.1
export NDK_ROOT=/path/to/android-sdk/ndk/27.2.12479018
export ECJ_JAR=/path/to/ecj-3.38.0.jar
export LLAMA_ROOT=/path/to/llama.cpp-b7400
export WHISPER_ROOT=/path/to/whisper.cpp-1.8.2
export SIGNING_KEYSTORE=/path/to/your-private-key.jks
export SIGNING_ALIAS=solus
read -rsp 'Keystore password: ' SIGNING_STORE_PASSWORD; echo
export SIGNING_STORE_PASSWORD
read -rsp 'Key password: ' SIGNING_KEY_PASSWORD; echo
export SIGNING_KEY_PASSWORD
./build.sh
```
Create a new signing key if needed using keytool (don't distribute your private keystore). A new certificate cannot install over an APK signed by a different cert. Build output is under build/. The supplied APK's development signing key is not included in the source archive.

## Tests and limitations

Run `bash tests/run-tests.sh` with a JDK and Python 3. It runs pure-Java regressions and checks manifest and backup policy. It does not exercise Android storage providers, biometrics, lifecycle, microphone permissions, reminders or JNI on a device.

The repository workflow checks regressions, builds an unsigned ARM64 APK and queries dependency advisories. It does not sign, upload or publish the app. For an unsigned local build with the same tools, omit the signing variables and run `UNSIGNED=1 ./build.sh`.

## 0.3.0 roadmap

- [ ] Compile/target Android API 36 and test API 28–36 behavior on physical ARM64 devices.
- [ ] Pin the complete toolchain, compare independent clean builds, and produce an Android App Bundle alongside sideload builds. Decide Play signing/update continuity with the maintainer before enabling any release signing.
- [ ] Audit native and Java security; add tests for ciphertext corruption, crash/interruption during migration and rotation of password wraps, lock/unlock timing, document providers and biometric invalidation.
- [ ] Improve vault onboarding and model installation without adding automatic downloads, accounts or telemetry; explain model provenance, storage space and optional hash verification.
- [ ] Review [Play target requirements](https://developer.android.com/google/play/requirements/target-sdk), permission declarations (especially background Wi-Fi/alarms), Data safety and the [privacy policy draft](PRIVACY-POLICY-DRAFT.md).
- [x] First phase: rule-based transcript tagging, entry-level hash/inverted index, changed-day posting updates, editable manual tags and paginated topic retrieval.
- [ ] Add optional model-assisted tag generation, user-managed aliases and tag overrides, encrypted persisted metadata if needed, continuing batch review, semantic deduplication and performance benchmarks.
- [ ] Add an explicit voice-command mode alongside journaling, with validated local reminder actions, confirmation for ambiguous or destructive requests, and a separate command history; ordinary memos remain notes.
- [ ] Plan the standalone cross-platform desktop edition, model selection, vault-format interoperability and the optional external read-only `ctx decrypt` interface. These are future capabilities, not requirements for publishing the existing Android beta.
- [ ] Run a closed beta covering migration, recording, offline inference, reminders and signed updates before any production submission.
- [ ] Evaluate F-Droid inclusion, build reproducibility, upstream sources and signature compatibility after licensing review.

## Contributing and licensing

See [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md) and the [dependency license review](DEPENDENCIES.md). This private review repository does not yet grant an open-source license for the app code; public release and license adoption are separate maintainer decisions. See [CHANGELOG.md](CHANGELOG.md) for release history.
