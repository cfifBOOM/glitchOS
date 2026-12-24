# Архитектура MintGlitchØS

Эта страница описывает опубликованный релиз **MintGlitchØS 2.0.0 для OnePlus 6T (`fajita`)** и отдельно обозначает дальнейшие планы. Технические имена модулей (`ContourHome`, `TrebuchetQuickStep`, `app.contouros.home`) сохранены для совместимости обновлений.

```mermaid
flowchart LR
    subgraph UI["Интерфейс MintGlitchØS («Обсидиан» OLED)"]
        HOME["ContourHome (priv-app, v27)<br/>Плитки + Живой портрет"]
        CHAT["AssistantActivity<br/>Чат, команды и экран"]
        SHADE["SystemUI (Dual Shade)<br/>Уведомления / ЦУ 2×2 + Микшер"]
        SET["Настройки (2 колонки)<br/>Шрифты MintDot / MintCut"]
    end

    subgraph AI["Гибридный ИИ, Память и SystemGuard"]
        ROUTER["BrainRouter<br/>LAN/HTTPS + KeyStore AES/GCM"]
        CLOUD["CloudBrain<br/>OpenAI-compatible API"]
        LOCAL["DialogService (:dialog)<br/>Qwen3.5-4B / 9B Q3_K_M · llama.cpp"]
        GUARD["SystemGuard + MintCacheGuardProvider<br/>Мягкий trim кэша + «Не выгружать»"]
        CARE["CareEngine & CareListener<br/>Сон · Заряд · Сводка + OTP-фильтр"]
    end

    subgraph SYS["Нативный слой ОС и Безопасность (Android 15 · Enforcing)"]
        TOOLS["AgentTools + ActionJournal (Undo)"]
        DNS["DnsResolver (C++)<br/>O(1) Hosts AdBlock + VPN Tethering"]
        ROOT["Root (3 режима)<br/>/product/bin/ksud · Mint41 Headless Recovery"]
        LOCK["Единый замок MG2<br/>PBKDF2-HMAC-SHA256 · Recovery Enforcing"]
        OTA["Обновления MintGlitchØS<br/>Signed A/B OTA (fajita.json)"]
    end

    HOME --> CHAT
    CHAT --> ROUTER
    ROUTER -->|онлайн| CLOUD
    ROUTER -->|офлайн-фолбэк| LOCAL
    LOCAL --> GUARD
    ROUTER --> TOOLS
    CARE --> TOOLS
    SET --> CARE
    SET --> ROOT
    SET --> LOCK
    TOOLS --> DNS
    SHADE -.->|синхронизация глитчей| HOME
    OTA -.->|беспроводные обновления| HOME
```

## Компоненты

- **Контур, Настройки и SystemUI:** плиточный домашний экран, двухколоночные Настройки в стиле «Обсидиан», обновлённый Центр управления (`2×2` связь, плеер, микшер приложений, мини-карточка Мяты и плитка показа экрана) и системные шрифты `MintDot` / `MintCut`. «Недавние» (`TrebuchetQuickStep`) сохранены без изменения оформления и жестов.
- **Мята и `SystemGuard`:** `BrainRouter` разделяет локальный и облачный пути с шифрованием ключей в `AndroidKeyStore` (`AES/GCM`) и строгим разбором LAN/HTTPS. Штатная локальная модель — `Qwen3.5-4B Q4_K_M`; для `Qwen3.5-9B Q3_K_M` на 10 ГБ ОЗУ используется `SystemGuard` с кооперативным `TRIM_MEMORY_BACKGROUND` (защищает закреплённые задачи, системные службы, список «Не выгружать» и `Termux`). XML экрана передаётся через unlinked-дескриптор без PNG и проходит фильтр одноразовых кодов.
- **Root и защита Recovery:** живое переключение `Без root` ↔ `KernelSU-Next v3.4.2` выполняется через `/product/bin/ksud` (без `sucompat` и исполнения из `/data/adb`). Установка и снятие `Magisk` идут через изолированный headless-режим Recovery (`Mint41`, без меню/Wipe/ADB, с переносом AVB1-футера и откатом на чистый `boot.img`). Единый замок `MG2` (`PBKDF2-HMAC-SHA256`, 200 000 итераций) защищает меню Recovery под `SELinux Enforcing`.
- **Сборка и проверки:** [BUILDING.md](https://github.com/cfifBOOM/glitchOS/blob/source-2.0.0/BUILDING.md), [VALIDATION.md](https://github.com/cfifBOOM/glitchOS/blob/source-2.0.0/VALIDATION.md), [лента OTA](../fajita.json) (только `fajita`).

## В планах, не в текущем релизе

- Перенос общих компонентов Мяты и Контура на другие модели с отдельной сборкой и проверкой аппаратной части (публичной сборки для POCO F7 Ultra пока нет).
- Локальная связка телефона, ПК и ноутбука для доступа к разрешённым файлам и резервным копиям.

[Назад к главной странице проекта](../README.md)
