# MCRW-SentryFix

Небольшой плагин-аддон к **Sentry** для **MC Real World** (`Paper 26.3`, Java 25).

### Что делает
- Закрывает баг модуля `item-control` в Sentry с обходом проверки через левую руку (`OFF_HAND`) и креатив-инвентарь.
- Подтягивает правила напрямую из `plugins/Sentry/modules/item-control.yml` (учитывает `sentry.bypass.item-control` и `whitelist`).
- Превращает любые найденные читерские предметы (сверхчары, атрибуты, неванильные зелья, техблоки) в переименованную **💩 Какашку** (`BROWN_DYE`) со звуком слизня.

### Команды и права
- `/sentryfix reload` (`sentryfix.admin`) — перечитать правила из конфига Sentry.

Разработано специально для проекта **[MC Real World](http://mcrealworld.ru)**.
