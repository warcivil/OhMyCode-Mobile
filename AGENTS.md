# OhMyCode Mobile — правила для агентов

Это Android-форк AntiGem. Основной сценарий — локальный OhMyCode на ARM64 в Termux. Сначала прочитай [инструкцию по сборке](scripts/ohmycode/README.md). Для задач в настройках см. также правила ниже. Исторические планы AntiGem описывают исходный проект.

## Ветка и совместная работа

Задачи можно брать прямо из чата. Создавать, привязывать или ждать одобрения issue для начала работы и открытия PR не требуется. [Порядок ревью](CONTRIBUTING.md) общий для разработчиков и агентов.

1. Проверь `git status -sb`, `git remote -v` и текущую ветку. В этом форке `origin` — `warcivil/OhMyCode-Mobile`, `upstream` — исходный AntiGem. Перед работой уточни по открытым PR и постановке задачи, кто уже меняет те же файлы.
2. Для новой задачи создай отдельную ветку от свежей `origin/main`. Одна задача — одна ветка и один PR в `warcivil/OhMyCode-Mobile` с базой `main`. Для продолжения существующей задачи используй её ветку. В общем рабочем каталоге с чужими изменениями создай отдельный `git worktree`.
3. Береги чужие правки. Добавляй в коммит конкретные файлы или участки, проверь `git diff --cached --stat` и `git diff --cached --check`. Не переписывай чужую историю, не сбрасывай чужие изменения. При конфликте проверь обе версии и повтори затронутые тесты.
4. Публикуй свою ветку и открывай PR по поручению пользователя. Прямой push в `main`, слияние PR, теги и публикация APK требуют явной команды. В PR укажи сценарий, что поменялось, как проверить, результаты и ограничения. Для UI приложи обезличенные скриншоты.
5. Изменения из AntiGem переноси выборочно с указанием исходного коммита. Сохраняй GPL и авторство. Не запускай унаследованные процессы публикации AntiGem для нашего приложения.

Так можно начать новую задачу в чистой рабочей копии.

```bash
git fetch origin
git switch -c fix/route-status origin/main
git submodule update --init --recursive
```

Имена веток — `feat/<задача>`, `fix/<ошибка>`, `docs/<тема>` или `chore/<задача>`. Пример для параллельной работы — `git worktree add -b feat/chat-search ../omc-chat-search origin/main`. Инициализируй подмодули и в новом каталоге.

## Что важно сохранить

- Android package — `ru.omc.app`. Его длина важна для переноса Termux. Пространство имён Kotlin — `ai.antigem`. Массовое переименование ломает сборку и миграции.
- Для пользователя доступен OhMyCode. В протоколе остаётся `AgentKind.OPENCODE`. За это отвечает `data/agent/MobileAgent.kt`. Проверь также восстановление настроек, старые чаты и запуск из виджета. Не возвращай другие движки, аналитику AntiGem и его каналы обновлений.
- `data/local/OhMyCodeRuntime.kt` устанавливает встроенное ядро. `agy_ide_bridge/pkg/opencode/` отвечает за запуск и связь. Сохраняй проверку манифеста, привязку к версии ядра и подтверждение действий. При сбое показывай ошибку без запуска постороннего CLI.
- `data/agent/opencode/LamaCatalog.kt` и `LamaStore.kt` отвечают за каталог, аккаунт и маршруты. В кэш цен записывай только публичные данные. При смене устройства или аккаунта сбрасывай персональное состояние и игнорируй запоздалые ответы. При сохранении проверяй исходную модель, устройство и версию порядка.
- В `ui/opencode/` показывай доступность каждого маршрута. Различай отсутствие данных, недоступность и отключение пользователем. Выключение маршрута сохраняет его место. Учитывай разницу тарифов, единиц оплаты, длинный контекст и отсутствие отдельных ставок. Цены и доступность бери из каталога.
- Проверяй, на каком устройстве выполняется действие. Сбой на удалённом сервере не должен переносить действие на телефон. Для изменений общих модулей проверь [платформы и режимы](docs/multiplatform_guide/README.md). Пути Kotlin выше даны от `app/src/main/java/ai/antigem/`.
- Не добавляй в Git ключи, данные входа, логи пользователей, личные пути, файлы подписи, APK и сгенерированные сборки ядра. Для примеров, тестов и скриншотов используй вымышленные данные.

## Интерфейс и проверка

- Новые надписи добавляй на русском и английском. Для мобильного интерфейса используй `res/values{,-ru}/ohmycode.xml` и `mobileString`, для общих переводов — `assets/i18n/{en,ru}.json`. Сохраняй параметры форматирования. Текст важных подтверждений при настройке должен поступать из ресурсов приложения.
- Локальную сборку и автоматические проверки без установки можно запускать по задаче. Для установки на телефон, запуска эмулятора, платных запросов и действий в продакшене нужно поручение пользователя. Учитывай уже выданные разрешения.
- Выбери проверки по изменённому коду из [инструкции](scripts/ohmycode/README.md). Для Kotlin запусти затронутые JVM-тесты, для Go — тесты `./pkg/opencode` с `OMC_TEST_BUNDLE`. Для упаковки проверь сборку ARM64 и `verify-apk.py`. При исправлении ошибки добавь тест, который воспроизводит её.
- Для экранов проверь светлую и тёмную темы, узкий экран, длинные русские подписи, загрузку, ошибку и повтор. Для маршрутов проверь один, два и четыре варианта, отмену, сохранение, возврат к авто и отсутствие статуса. Для первого запуска проверь также продолжение после прерывания.
- В конце сообщи, что проверено на JVM, что на реальном устройстве, что осталось непроверенным и где лежат результаты. Для отложенных задач используй `notes.md`, когда об этом просит пользователь.

## Справка и настройки

### Keep the built-in /antigem guide current
- For questions about using a released app, start with the [published app guide](app-guide/README.md). Match the user's version and channel before quoting Settings paths. The release workflow refreshes these copies from the build.
- The Android build packages `skills/antigem/SKILL.md` and its references from `generateSettingsIndex`. Settings labels, hints, keywords and paths come from the existing search tags and page enums. Keep those accurate. Never edit generated assets.
- When adding or changing a user-facing workflow, shortcut, prerequisite or troubleshooting step that the settings index cannot describe, update `app/src/main/guide/app.md` in the same change. Use a short topic heading and concrete steps with the labels users see. Leave out credentials, account data, project paths and personal settings.
- When changing how Settings pages or parents are declared, keep `buildSrc/src/main/kotlin/ai/antigem/guide/GuideWriter.kt` aligned with the search breadcrumbs.

### Eta chat UI reference
- For Eta visual or interaction work, read `docs/eta_ui_guide/PROGRESS.md` and the relevant phase. Compare against the actual [pinned Eta source](https://github.com/Mangi-11/Eta/tree/0fbbd4b0b1a3559815bbc3f2cb830db529775e95) in `.references/Eta/` before choosing measurements, materials, icons or motion. This local checkout is ignored by Git and is for reference only.
- Under `.references/Eta/app/src/main/kotlin/io/github/mangi/eta/ui/`, start with `app/AgentAppShell.kt`, `components/TopBarBackdrop.kt` and `components/AgentModelPicker.kt` for the header. See `components/GlassBackdrop.kt`, `components/chat/AgentChatBody.kt` and `components/chat/AgentChatInputBar.kt` for the empty and populated chat backdrops, footer gradient and input glass.
- Preserve the mobile fork’s OhMyCode controls and the taller editor. Record adaptations and source attribution in the phase log.

### Settings design for every page and subpage
- Read [Settings design rules](docs/eta_ui_guide/08-settings/design.md) before changing Settings UI. Follow [8.alpha](docs/eta_ui_guide/08-settings/alpha.md) for Appearance and Chat & navigation. These rules supersede the earlier nested tile and summary designs.
- Match `SettingsHome` at every depth. Use shared card colors, spacing, plain 24 dp outline icons with no tile or colored background, and title-only links with a mirrored chevron. No subtitle, description, value or badge on a link. Keep search context in search.
- Put every option, checkbox, switch, choice, slider, reorder item, action and subsection in a grouped card, including single rows. Use theme roles for controls and actions. Keep previews small, clearly labeled, local to the choice and free of real side effects. Preserve necessary warnings, accessibility, search targets and caller history.

### Settings platform support and ownership
- For each new or changed Settings page, subpage and row, declare or inherit the [supported clients, owner and requirements](docs/multiplatform_guide/SETTINGS.md#platforms-and-owners). Set page defaults and override only exceptions. Distinguish the device displaying Settings from the host, profile, workspace or account affected. Keep local preferences local.
- Apply the same availability rules to the UI, search, shortcuts, restored routes and Jarvis/MCP access. Keep the generated guide aligned with each build's platform support. Bind edits to the original target. Never redirect a failed remote save or infer a grant from a connection.
- Until [phase 21a](docs/multiplatform_guide/21a.md) supplies shared rules, use the existing availability checks and document new defaults or exceptions in the Settings ledger or owning phase. Preserve the search tag syntax below.

### Settings search: tag every new Settings row
Settings has a search (`app/src/main/java/ai/antigem/ui/settings/search/`). Pages are found automatically (the
`SettingsSection` enum and the agents' sub-page enums); a single row is found only when it is tagged.
When you add a row to any Settings page (switch, slider, choice, text field, action button, card title), tag it where
it is written, with the same `L.…` title text the row shows:

```kotlin
SearchableSetting(SettingsSection.TERMINAL, L.a.b.title, hint = L.a.b.description, keywords = "other words") {
    MyRow(title = L.a.b.title, …)
}
// or, when the row takes a modifier:
modifier = Modifier.searchableSetting(SettingsSection.TERMINAL, L.a.b.title)
```

- Arguments must be plain: `SettingsSection.X` (the page that shows the row), `L.a.b.c` texts (no L functions with
  `{placeholders}`, no templates, no variables), string literals for `keywords` / `page` / `jarvis`.
- Claude Code / OpenCode / Codex / DeepSeek Harness sub-pages: section `CLAUDE_PAGE` (`OPENCODE_PAGE`, `CODEX_PAGE`,
  `DSH_PAGE`) plus `page = "ENUM_NAME"`. `jarvis = "key"` only for a key of JarvisMcp's `settings` list (search then
  shows its value, a switch for true/false ones).
- No separate search file and no extra en.json text: the `generateSettingsIndex` build task writes the index from these
  tags and stops the build on a wrong argument (it names the file and line).
- Don't tag rows of user data (each server, theme, plugin) or rows that only open another page. Full notes:
  `ui/settings/search/SettingsSearchApi.kt`.
