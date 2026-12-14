# Архитектура MintGlitchØS

Эта страница описывает опубликованный снимок **1.0.0 для OnePlus 6T (`fajita`)** и отдельно обозначает дальнейшие планы. Внутренние имена в схеме сохранены такими, как в исходниках этого релиза.

```mermaid
flowchart LR
    subgraph UI["Интерфейс glitchOS (OLED Dark)"]
        HOME["ContourHome (priv-app)<br/>Плитки + Живой портрет"]
        CHAT["AssistantActivity<br/>Чат и команды"]
        SHADE["SystemUI (Dual Shade)<br/>Уведомления / Плиточный ЦУ"]
        SET["Настройки → Система → glitchOS"]
    end

    subgraph AI["Гибридный ИИ и Забота"]
        ROUTER["BrainRouter"]
        CLOUD["CloudBrain<br/>OpenAI-compatible API"]
        LOCAL["DialogService (:dialog)<br/>Qwen3.5-4B · llama.cpp"]
        CARE["CareEngine & CareListener<br/>Сон · Заряд 15% · Сводка"]
    end

    subgraph SYS["Нативный слой ОС (Android 15)"]
        TOOLS["AgentTools (17 действий)<br/>+ ActionJournal (Undo)"]
        DNS["DnsResolver (C++)<br/>O(1) Hosts AdBlock"]
        NET["Tethering VPN Upstream<br/>+ Private DNS"]
        OTA["Обновления glitchOS<br/>Signed A/B OTA (fajita.json)"]
    end

    HOME --> CHAT
    CHAT --> ROUTER
    ROUTER -->|онлайн| CLOUD
    ROUTER -->|офлайн-фолбэк| LOCAL
    ROUTER --> TOOLS
    CARE --> TOOLS
    SET --> CARE
    SET --> DNS
    TOOLS --> DNS
    TOOLS --> NET
    SHADE -.->|синхронизация глитчей| HOME
    OTA -.->|беспроводные обновления| HOME
```

## Компоненты

- **Контур и SystemUI:** плиточный домашний экран, интерфейс Мяты, уведомления и Центр управления. Обои и графические материалы остаются в [каталоге assets](../assets/).
- **Мята:** `BrainRouter` разделяет локальный и облачный пути, `DialogService` обслуживает локальный диалог; `CareEngine` отвечает за проактивные подсказки. Облачный режим не следует считать эквивалентом локального по приватности.
- **Системные команды:** системный слой выполняет поддерживаемые команды и фиксирует обратимые операции в `ActionJournal`. Технические подробности сборки и проверок: [BUILDING.md](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md), [VALIDATION.md](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/VALIDATION.md).
- **Обновления:** [действующая лента](../fajita.json) относится только к `fajita`. Ветка устройства и экспериментальные коммиты сами по себе не публикуют новый ZIP.

## В планах, не в текущем релизе

- Переиспользовать Мяту и интерфейс на разных устройствах, но отдельно собирать и проверять прошивку для каждой модели. Один установочный ZIP для разных телефонов не планируется. Публичной сборки для POCO F7 Ultra пока нет.
- Связать телефон и компьютер для доступа к разрешённым файлам и резервным копиям.
- Разделить сохранение готовых сборок, проверку обновления и публичный выпуск OTA.

[Назад к главной странице проекта](../README.md)
