# TrueSeekr Browser — Backup & Restore Architecture

## 1. Archive Format (`.zip`)

Backups are exported as portable `.zip` archives using the suggested filename:

```text
TrueSeekr-MangaBrowser-Backup-YYYY-MM-DD.zip
```

Inside the archive (`BrowserBackupZipCodec`), three UTF-8 JSON entries are written:

1. `manifest.json`
   - `format`: `"trueseekr_manga_browser_backup"`
   - `backupSchemaVersion`: `2` (`BrowserBackupSnapshot.CURRENT_VERSION`)
   - `appVersionName`, `appVersionCode` (from `BuildConfig`)
   - `createdAtMs` (epoch milliseconds)
   - `checksums`: lowercase SHA-256 hex digests for `data/app-data.json` and `data/settings.json`
   - `counts`: real parsed counts (`bookmarksCount`, `historyCount`, `tabsCount`, `tabGroupsCount`, `readingProgressCount`, `seriesPresetsCount`, `mangaTagsCount`, `siteSettingsCount`, `customBlockRulesCount`, `directoriesCount`, `adFilterListsCount`, `settingsCount`)

2. `data/app-data.json`
   - `activeTabId`
   - `bookmarks`
   - `history`
   - `tabGroups`
   - `tabs` (metadata only — `savedStateBlob` is never exported)
   - `siteSettings`
   - `customBlockRules`
   - `seriesPresets`
   - `mangaTags`
   - `readingProgress`

3. `data/settings.json`
   - `settings`: serialized via `BackupSettingsRegistry` (all persistent `BrowserSettingsState` / `BrowserPreferences` keys)
   - `directories`: managed Manga Library directories (`id`, `displayName`, `treeUri`, `isDefault`, `defaultKindId`, `providerAuthority`, `pathHint`, `orderIndex`)
   - `adFilterLists`: filter subscription metadata (`name`, `url`, `isEnabled`)

Legacy v1 single-JSON backups (`trueseekr_browser_backup` / `trueseekr_backup`) remain readable through `BrowserBackupZipCodec.decodeAuto(...)`.

---

## 2. Strict Security & Exclusion Policy (`SensitiveBackupGuard`)

Backups use a strict **allowlist** (`BackupSettingsRegistry` + typed entity records) plus `SensitiveBackupGuard.stripSensitiveEntries(...)`. The following are **NEVER** exported or imported:

- Passwords, passcodes, passphrases
- Authentication tokens (`auth_`, `token`) and session IDs
- Cookies (`CookieManager` / WebView cookies) and WebView `savedStateBlob` binary bundles
- API keys, private keys, TOTP secrets, recovery credentials
- Raw SQLite/Room `.db`, `-wal`, `-shm` files
- OS `DownloadManager` queue IDs
- Native adblock filter cache binaries (`.cache` / downloaded rules payloads; only subscription URLs & enabled states are exported)
- Actual `.cbz` / `.zip` manga archives or cover image binaries on disk

---

## 3. Validation, Transaction Safety & Merge/Replace Modes

Before modifying any database table or DataStore preference:

1. `BrowserBackupZipCodec.decodeAuto(...)` checks ZIP signatures, defends against Zip Slip (`..`) and oversized entries, verifies required entries (`manifest.json`, `data/app-data.json`, `data/settings.json`), validates `format` and `backupSchemaVersion`, and verifies **SHA-256 checksums** of both JSON payloads. Any mismatch aborts with `BackupInvalidReason.CHECKSUM_MISMATCH`.
2. `ImportBackupConfirmDialog` displays the **real parsed counts** from the validated snapshot and warns the user when restored directories need Android SAF folder reconnection.
3. `BrowserRepository.applyBackupSnapshot(...)` applies all Room mutations inside a single atomic `database.withTransaction { ... }`:
   - **Merge (`ImportMode.MERGE`)**: preserves existing records and inserts only non-conflicting bookmarks, history items, tabs/groups (with remapped IDs on collision), site rules, series presets, tags, reading progress, directories, and ad filter subscriptions.
   - **Replace (`ImportMode.REPLACE`)**: clears app database records and replaces them with the backup snapshot, restoring settings cleanly. **Replace never deletes actual manga `.cbz`/`.zip` files from device storage.**

---

## 4. Storage Access Framework (SAF) Directory Reconnection

Android SAF URI permissions (`takePersistableUriPermission`) are bound to the originating app installation/device and cannot be silently restored from a backup file alone.

- Export stores `displayName`, `treeUri`, `providerAuthority`, `pathHint`, and `orderIndex`.
- On import, `BrowserRepository.applyBackupSnapshot(...)` preserves all directory entries, their custom display names, and their order without silently switching the user's selected directory.
- Directories lacking an active read tree permission are surfaced in `MangaLibraryUiState.reconnectionNeededDirectoryIds`, showing a reconnection prompt (`"เชื่อมต่อโฟลเดอร์ใหม่"`) and badge in `MangaLibraryScreen` so the user can re-grant access in one tap.

---

## 5. Permanent Global Rule — Adding Any New Setting

Every new persistent preference or setting added to `BrowserPreferences` / `BrowserSettingsState` **MUST** automatically participate in backup Export and Import:

1. Declare the key name in `BrowserPreferences.Keys.ALL_DECLARED_KEY_NAMES`.
2. Add a `BackupSettingDescriptor` entry to `BackupSettingsRegistry.descriptors` (unless it is a runtime entity pointer in `data/app-data.json`, in which case add its key to `BackupSettingsRegistry.APP_DATA_COVERED_PREF_KEYS`).
3. Keep `BackupSettingsRecord` and `BrowserRepository` aligned with the new setting.
4. Run `GroupExitAndBackupUnitTest` — the test `backup settings registry covers every declared preference key` fails automatically if any key in `BrowserPreferences.declaredPreferenceKeyNames()` is missing from `BackupSettingsRegistry`.
