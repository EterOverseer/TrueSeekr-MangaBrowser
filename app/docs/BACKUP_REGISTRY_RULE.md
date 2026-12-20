# Backup Registry & Smart Navigation Schema Rule

Every persistent DataStore preference declared in `BrowserPreferences.Keys.ALL_DECLARED_KEY_NAMES` **MUST** be registered in `BackupSettingsRegistry` (or listed in `APP_DATA_COVERED_PREF_KEYS` if stored in `app-data.json`).

## Security Rule (`SensitiveBackupGuard`)
Never export or import passwords, auth tokens, cookies, API keys, private keys, TOTP secrets, recovery secrets, or session IDs.

## Smart Navigation Schema (`v2` layout & Backup `v4`)
- Bottom bar layout strings use versioned format: `v2|b=<buttons>|m=<menu>|sp=<btn:action,...>|lp=<btn:action,...>`.
- Legacy `v1` and unversioned `bottom|menu` strings are automatically migrated via `BrowserCustomLayoutConfig.decodeWithReport(...)` with `compatibilityWarnings`.
- Navigation Profiles (`default`, `reading`, `custom`) are stored independently in `nav_profiles_config` so switching profiles never overwrites `custom`.
- Unknown or unavailable action IDs are skipped safely and reported in `BrowserBackupSnapshot.compatibilityWarnings`.
- Backup schema version is `4`; v1–v3 backups remain importable with safe defaults for newly added fields (`smartNavHapticsEnabled`, `smartNavShowHoldIndicator`, `activeNavProfileId`, `navProfilesConfigEncoded`).

## Verification
`BackupSettingsRegistry.findUncoveredPrefKeys(BrowserPreferences.declaredPreferenceKeyNames())` must always return an empty set.
