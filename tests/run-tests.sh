#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$OUT" tests/NoteStore.java tests/MemoryIndexTest.java tests/NoteFormatTest.java tests/CatalogSummaryTest.java tests/ReminderPlanTest.java tests/NoteEditsTest.java tests/SafeImportTest.java tests/VaultCryptoTest.java tests/AutoTagsIndexTest.java tests/MemoryShortcutsTest.java tests/VaultLockTimerTest.java tests/FocusedRetrievalTest.java tests/PersistentMemoryIndexTest.java tests/UnlockPromptPolicyTest.java app/src/main/java/me/solus/pocket/{AutoTags,MemoryIndex,NoteFormat,NoteEdits,MemoryCatalog,SummaryEngine,ReminderPlan,SafeImport,VaultCrypto,VaultSession,MemoryShortcuts,VaultLockTimer,PersistentMemoryIndex,UnlockPromptPolicy}.java
java -cp "$OUT" me.solus.pocket.NoteFormatTest
java -cp "$OUT" me.solus.pocket.MemoryIndexTest
java -cp "$OUT" me.solus.pocket.CatalogSummaryTest
java -cp "$OUT" me.solus.pocket.ReminderPlanTest
java -cp "$OUT" me.solus.pocket.NoteEditsTest
java -cp "$OUT" me.solus.pocket.SafeImportTest
java -cp "$OUT" me.solus.pocket.VaultCryptoTest
java -cp "$OUT" me.solus.pocket.AutoTagsIndexTest
java -cp "$OUT" me.solus.pocket.MemoryShortcutsTest
java -cp "$OUT" me.solus.pocket.VaultLockTimerTest
java -cp "$OUT" me.solus.pocket.FocusedRetrievalTest
java -cp "$OUT" me.solus.pocket.PersistentMemoryIndexTest
java -cp "$OUT" me.solus.pocket.UnlockPromptPolicyTest
python3 tests/manifest_security.py
