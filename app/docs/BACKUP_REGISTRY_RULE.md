# Backup Registry & Smart Navigation Schema Rule

Every persistent DataStore preference declared in `BrowserPreferences.Keys.ALL_DECLARED_KEY_NAMES` **MUST** be registered in `BackupSettingsRegistry` (or listed in `APP_DATA_COVERED_PREF_KEYS` if stored in `app-data.json`).

## Security Rule (`SensitiveBackupGuard`)
Never export or import passwords, auth tokens, cookies, API keys, private keys, TOTP secrets, recovery secrets, or session IDs.

## Smart Navigation 6-Button Schema (`v2` layout & Backup `v5`)
- Default Bottom Navigation layout has **exact 6 positions**: `back`, `forward`, `home`, `tabs`, `process_center` (integrated Mini Process Widget), and `menu` (actual TrueSeekr Browser app icon opening the existing Overflow Menu).
- **All Long Press actions default to `none`** in the Default and built-in profiles. Users configure secondary Long Press actions manually through Custom Layout.
- Bottom bar layout strings use versioned format: `v2|b=<buttons>|m=<menu>|sp=<btn:action,...>|lp=<btn:action,...>`.
- Legacy `v1`, unversioned `bottom|menu`, old 6-button (`save_manga` + `menu`), and old 5-button Smart Navigation defaults are automatically migrated via `BrowserCustomLayoutConfig.decodeWithReport(...)` with `compatibilityWarnings`.
- Navigation Profiles (`default`, `reading`, `custom`) are stored independently in `nav_profiles_config` (5th optional `~`-delimited field stores `processWidgetDisplayMode`: `compact`, `standard`, or `expanded`) so switching profiles never overwrites `custom`.
- Unknown or unavailable action IDs are skipped safely and reported in `BrowserBackupSnapshot.compatibilityWarnings`.
- Backup schema version is `5`; v1–v4 backups remain importable with safe defaults for newly added fields (`smartNavHapticsEnabled`, `smartNavShowHoldIndicator`, `activeNavProfileId`, `navProfilesConfigEncoded`, `processWidgetDisplayModeId`).

## Verification
`BackupSettingsRegistry.findUncoveredPrefKeys(BrowserPreferences.declaredPreferenceKeyNames())` must always return an empty set.
