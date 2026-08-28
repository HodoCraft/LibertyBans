# Per-Player Message Localization (i18n) — Implementation Plan

> 中文摘要：本计划实现"每条消息按接收者客户端语言自动本地化"。现状是仓库已有 11 种语言的 `messages_*.yml`，但 `config.yml` 的 `lang-file` 只能全服选一种语言。改造后，每条消息按接收者 locale 解析，回退链为 `玩家 locale → lang-file → 内置英文默认`；新增 `per-player-language-selection` 开关（默认开启）；语言文件改为扫描 `lang/` 目录动态发现。消息保持"可编辑的 yml 配置"特性，不重写为 Adventure TranslationRegistry。

## 1. Goals and Non-Goals

**Goals**

- Every message in `MessagesConfig` is resolved per recipient's client locale.
- Automatic locale detection only (no manual `/language` command in this iteration).
- Fallback chain: `player locale → lang-file → built-in English defaults`.
- New `per-player-language-selection` toggle, default **ON**; `lang-file` becomes the console / fallback / server language.
- Language discovery by scanning the plugin's `lang/` directory at startup and on reload.

**Non-Goals**

- No new translations (the 11 existing languages stay as-is).
- No changes to the `bans-api` public API.
- No rewrite to Adventure `TranslationRegistry` / MiniMessage translation keys — messages remain editable yml configs (dazzleconf + `%VAR%`), which is a core LibertyBans feature.

## 2. Current State (Audit Summary)

- 11 bundled `messages_*.yml` files, registered in `Translation.java`, copied into the plugin's `lang/` folder on first run (`StandardConfigs.createLangFiles`, line 131-155).
- `config.yml`'s `lang-file` (`MainConfig.java:47-51`, default `en`) selects a **single** server-wide language; `StandardConfigs.reloadConfigs()` (line 114-122) loads exactly one file into a singleton `MessagesConfig`.
- 22 call sites read `configs.getMessagesConfig()` directly; `Formatter.messages()` (`Formatter.java:96-98`) and `Interlocutor` bind to that singleton.
- All four message flows follow a **"format once → broadcast"** pattern:

  | Flow | Key code | Has recipient context? |
  |---|---|---|
  | Command replies | `AbstractSubCommandGroup`, `CommandsCore.java:78`, `ListCommands`, `StandardArgumentParser` via `CmdSender.sendMessage*` | Yes (sender on hand), but `CmdSender` has no `locale()` |
  | Staff broadcast | `StandardLocalEnforcer.java:113-124` → `formatter.formatWithPunishment` formats once → `EnvEnforcer.sendToThoseWithPermission` (`AbstractEnvEnforcer.java:62-94`) fans out one pre-built `Component` | No — recipients only appear inside the send loop |
  | Victim enforcement (kick/mute/warn) | `enforceArrestsAndNotices` → `formatter.getPunishmentMessage` formats once → `enforcementCallback(player)` sends the same `Component` to every affected player; on proxies the `Component` crosses the wire via the `KickPlayer` plugin message | No — one message serves all victims |
  | Join/quit/alt notifications | `Gatekeeper`, `AltNotification.java:60` (broadcast), `AltCheckFormatter` | Mixed |

- Formatting sections (`formatRelative` time units / grammar, `punishmentTypeDisplay`, `permanentDisplay`, `globalScopeDisplay`, `playerNameUnknown`, prefix, IP-censor text) are **all locale-dependent**, and all 11 translation files already contain these sections (verified). So per-player formatting needs no new translation data — but the entire formatting pipeline must become locale-aware, not just the message templates.

## 3. Design Decisions

| # | Decision | Content |
|---|---|---|
| 1 | Coverage | All four flows are per-player; console always uses `lang-file` |
| 2 | Fallback chain | player locale → `lang-file` → built-in English defaults (dazzleconf fills missing keys with English defaults automatically) |
| 3 | Broadcast refactor | Group recipients by resolved locale; format once per group; send to the group |
| 4 | Formatter | Per-locale instances via a factory + cache |
| 5 | Toggle | New `per-player-language-selection`, default **ON**; `lang-file` becomes console / fallback / server language |
| 6 | Language discovery | Scan `lang/messages_*.yml` at startup/reload; `Translation` enum retained only for copying bundled files on first run |
| 7 | Manual override | None — client-locale auto-detection only |
| 8 | Deliverable | This plan, committed on branch `feature/message-i18n` |

## 4. Architecture

### 4.1 New Components (bans-core)

- **`LocaleResolver`** (`core.config`): resolves a `Locale` to an available translation locale. Rule: exact language+country match (e.g. `zh_CN` → `zh_cn` file) → language-only fallback (`zh`) → `lang-file` locale → built-in English (null → dazzleconf defaults). Cached.
- **Per-locale config loading**: replace the singleton `messagesHolder` (`StandardConfigs.java:48`) with a `Map<Locale, ConfigHolder<MessagesConfig>>` built by scanning `lang/messages_*.yml`; rebuilt on `/libertybans reload`.
- **`FormatterFactory`**: `Formatter` becomes bound to a locale-specific `MessagesConfig` (shared deps — `Configs` for main-config timezone/date, `uuidManager`, `scopeManager`, `AbacusForIds`, `futuresFactory` — stay singleton). A `Map<Locale, Formatter>` cache (each per-locale `Formatter` is immutable and thread-safe); the default formatter is the `lang-file` locale. Expose via `forLocale(Locale)` on `InternalFormatter` or a dedicated factory class.
- **`LocaleProvider`** (`core.env` abstraction): `Optional<Locale> localeFor(CmdSender)` / `Optional<Locale> localeFor(P)`, implemented per platform; `CmdSender` interface gains `Locale getLocale()`.
- **`Configs` API extension**: keep `getMessagesConfig()` (returns the `lang-file` language, for console and recipient-less paths), add `getMessagesConfig(Locale)`.

### 4.2 Platform Locale Extraction (critical constraint)

**The core library compiles against Adventure 4.7.0, where `Audience.locale()` does not exist (added in Adventure 4.13). It cannot be relied upon.** Use platform-native APIs behind `LocaleProvider`:

| Platform | Source |
|---|---|
| Spigot / Paper | `Player.getLocale()` (returns e.g. `en_us`; parse to `Locale`; fall back to `lang-file` on old versions without it) |
| BungeeCord | `ProxiedPlayer.getLocale()` |
| Velocity | `Player.getEffectiveLocale()` (Adventure 5 via `adventure5-common`) |
| Sponge | `Player.locale()` |
| Fabric | Client language from `ClientOptions` (mixins already exist in `ConnectionListenerMixin`; fall back to `lang-file` if unavailable) |
| Standalone | Always `lang-file` |

### 4.3 Flow Refactors

1. **Command replies**: `AbstractCmdSender` / commands resolve the formatter and `MessagesConfig` via `sender.getLocale()`; the prefix is also per-locale (`formatter.forLocale(locale).prefix(...)`).
2. **Staff broadcast**: `EnvEnforcer` gains a locale-grouping overload (e.g. `sendToThoseWithPermission(permission, Function<Locale, ComponentLike>)`); `StandardLocalEnforcer` moves `formatter.formatWithPunishment` inside the loop — group players by resolved locale, format once per group, fan out to the group; IP censorship stays per-recipient.
3. **Victim enforcement**: `enforcementCallback` formats the kick/mute/warn message per player's locale using the cached per-locale formatter (async — collected into the `CentralisedFuture`); plugin-message kicks localize the `Component` **before** packing it into `KickPlayer.Data`.
4. **Join/quit/alt**: `Gatekeeper` (player context) uses the player's locale directly; `AltNotification` goes through the refactored broadcast path.

### 4.4 Config Surface and Reload

- `MainConfig` gains `per-player-language-selection` (default `true`), with comments explaining that `lang-file` is now the fallback / console language.
- `/libertybans reload` rebuilds: language scan → `LocaleResolver` → per-locale config cache → formatter cache.

## 5. Risks and Sharp Points

1. **Adventure 4.7 vs `Audience.locale()`** — solved in §4.2, but implementers must not take the `Audience` route.
2. **Async-ification** — `Police` / `dispatchPolice` use a synchronous `Consumer<P>` callback (`AbstractEnvEnforcer.java:102-115`); per-player formatting in the victim path is async, so the callback must submit per-player futures and fold them into the returned `CentralisedFuture` without blocking the main thread.
3. **Translation quality** — formatting sections exist in all 11 files but quality varies (e.g. `messages_zh_cn.yml:366` still has `and: 'and '` in English) — track as translation follow-up, not a code blocker.
4. **Performance** — loading 11-12 yml files at startup + caching; broadcast formats once per distinct locale (≤ number of languages); the per-player `KickPlayer` path should be benchmarked.
5. **Compatibility** — `getMessagesConfig()` is retained (console / legacy call sites); `bans-api` is untouched; addons that create punishments through the public API get per-player localization automatically (it happens inside core).

## 6. Test Plan

- **Unit**: `LocaleResolver` (exact match / language-level fallback / full fallback chain); per-locale config loading and dazzleconf missing-key fill-in.
- **Integration**: in the style of `SpigotEnvTest` — two players with different locales, verify each receives a localized broadcast / kick message.
- **Regression**: with the toggle OFF, behaviour is byte-identical to current.

## 7. Work Breakdown (suggested commit order)

1. `LocaleResolver` + per-locale config loading + `Configs` API extension
2. `Formatter` per-locale factory + `Interlocutor` locale-awareness
3. `core.env`: `LocaleProvider` abstraction + `CmdSender.getLocale()`
4. Per-platform locale extraction (spigot / bungee / velocity / sponge / fabric / standalone)
5. Broadcast + victim paths per-locale (`StandardLocalEnforcer` / `AbstractEnvEnforcer` / `EnvEnforcer`)
6. Command replies per-sender
7. Join/quit/alt notifications
8. `MainConfig` toggle + reload wiring
9. Tests + docs (this plan → implementation doc)
