<div align="center">

<img src="assets/hero-banner.png" alt="MintGlitchØS — Android 15 OS для OnePlus 6T (fajita)" width="100%" />

<br />
<br />

[![Release](https://img.shields.io/github/v/release/cfifBOOM/glitchOS?style=for-the-badge&label=RELEASE&color=BBF2CF&labelColor=11151E)](https://github.com/cfifBOOM/glitchOS/releases/latest)
[![Android 15](https://img.shields.io/badge/ANDROID-15-CBC3F3?style=for-the-badge&labelColor=11151E)](#архитектура)
[![Device](https://img.shields.io/badge/ONEPLUS%206T-FAJITA-BBF2CF?style=for-the-badge&labelColor=11151E)](#устройство-и-планы)
[![Hybrid AI](https://img.shields.io/badge/AI-CLOUD%20%2B%20QWEN3.5--4B-CBC3F3?style=for-the-badge&labelColor=11151E)](#возможности)
[![Signed OTA](https://img.shields.io/badge/A%2FB%20OTA-SIGNED-BBF2CF?style=for-the-badge&labelColor=11151E)](#установка-и-ota)

<br />

[Возможности](#-возможности) · [Визуальный стиль](#-визуальный-стиль) · [Архитектура](#-архитектура) · [Установка и OTA](#-установка-и-ota) · [Исходный код](#-исходный-код) · [Дорожная карта 1.0](#-дорожная-карта-к-100) · [Changelog](CHANGELOG.md) · [English](#-english-overview)

</div>

---

# MintGlitchØS — прошивка Android 15 для OnePlus 6T (fajita)

**MintGlitchØS** (MintGlitchOS, ранее glitchOS) — авторская операционная система на базе **Android 15 (AOSP)** для **OnePlus 6T / McLaren Edition (`fajita`)**. Вместо набора сторонних костылей поверх стока система переписывается нативно на уровне фреймворка, `SystemUI`, `DnsResolver` и системного `priv-app`, а все обновления доставляются подписанными **A/B OTA** без потери данных.

В центре системы — **живая ИИ-помощница** с собственным характером и системными правами: она общается с тобой на одном экране, управляет телефоном напрямую без лишних подтверждений, ведёт журнал отменяемых действий и заботится о режиме сна, заряде и экранном времени.

---

## ✨ Возможности

<table>
<tr>
<td width="50%" valign="top">

### 🤖 Живая помощница и гибридный мозг
- **Гибридный роутер (`BrainRouter`):** облачный OpenAI-совместимый клиент (по умолчанию Gemini API, ключ хранится только в защищённой CE-памяти телефона) + автоматический **офлайн-фолбэк на локальную `Qwen3.5-4B`** (`llama.cpp`).
- **Живое присутствие:** 11 пиксель-лоченных поз и кадров, 4-фазное анатомическое моргание, 3 глитч-эффекта (`slice-tear`, хроматический сдвиг RGB, CRT-сканлайн).
- **Уважение личных границ:** по фразе *«оставь меня»* отворачивается в угол карточки и ставит авто-заботу на паузу, пока ты не напишешь *«вернись»*.

</td>
<td width="50%" valign="top">

### 🛠️ Системные «руки» (`priv-app`) и отмена
- **17 нативных действий сразу без лишних диалогов:** таймеры, будильники, напоминания, «Не беспокоить», Wi-Fi, Bluetooth, яркость, фонарик, режим звонка, экономия заряда, hosts-блокер, Private DNS, раздача VPN, запуск приложений, экранное время и сводка уведомлений.
- **Журнал действий (`ActionJournal`):** каждая обратимая операция пишется в журнал — прямо в чате работают команды `журнал`, `отмени последнее`, `обнови hosts`.
- **Чистый чат:** никаких лишних кнопок настроек внутри диалога — вся конфигурация вынесена в штатные `Настройки → Система → glitchOS`.

</td>
</tr>
<tr>
<td width="50%" valign="top">

### 🪟 Плиточный интерфейс и Dual Shade
- **Домашний экран в духе Windows Mobile:** 2-страничный свайп-дом (`SwipePanel`) с живыми плитками `1×1`, `2×2`, `4×2`, `4×4` и полным списком приложений по свайпу влево.
- **Разделённая шторка (Dual Shade):** свайп слева открывает уведомления (повторный свайп остаётся в списке), справа — **плиточный Центр управления** (`10dp` карточки, `8dp` иконки, сиреневая обводка `#38CBC3F3`, 2 крупные верхние карточки + ряд по 3 переключателя, процент яркости у ползунка, штатный редактор порядка).
- **Нативная тёмная OLED-палитра и бутанимация `v4`:** фиксируется поверх системного Monet с максимальным приоритетом (`ThemeOverlayController`), а загрузка сопровождается бесшовной OLED-анимацией без рамки.

</td>
<td width="50%" valign="top">

### 🛡️ Забота, приватность и Root/модули (`KernelSU-Next`)
- **Проактивная забота (`CareEngine`):** ночной DND и напоминание о сне, авто-экономия на 15%, контроль экранного времени, утренняя сводка, локальное чтение уведомлений с барьером против prompt-injection.
- **Root и модули прямо в ядре (`KernelSU-Next v3.4.2`):** встроен в ядро 4.9.337 (переживает A/B OTA, скрыт через `kernel_umount`, поддерживает модули Magisk / KernelSU). Управление открывается прямо из `Настройки → Система → glitchOS → KernelSU-Next`.
- **Чистая система и сеть без костылей:** нативный `O(1)` hosts-блокер рекламы прямо в `DnsResolver` (SELinux Enforcing), раздача VPN через точку доступа, деблоат 16 лишних стоковых приложений, встроенный **Brave** и минимальный **Google Play**.

</td>
</tr>
</table>

---

## 🎨 Визуальный стиль

<div align="center">
  <img src="assets/visual-showcase.png" alt="Визуальный стиль glitchOS — живые позы и глитч-эффекты" width="100%" />
  <br /><br />
  <img src="assets/wallpapers-showcase.png" alt="Встроенные OLED-обои glitchOS 1080x2340" width="100%" />
</div>

---

## 🧩 Архитектура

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

---

## 📲 Установка и OTA

Актуальные подписанные сборки и контрольные суммы `SHA-256` публикуются в разделе [**GitHub Releases**](https://github.com/cfifBOOM/glitchOS/releases).

- **Актуальный стабильный релиз:** [`glitchOS 1.0.0 (fajita-v1.0.0)`](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0)
- **OTA-лента:** [`fajita.json`](fajita.json) — используется встроенным приложением **«Обновления glitchOS»** для беспроводного обновления между подписанными сборками с сохранением приложений, настроек и данных.
- **Сборка и переходы:** подробная инструкция по сборке из исходников и подключению локальной модели `Qwen3.5-4B` находится в ветке исходников ([`BUILDING.md`](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md) · [`FIRST-ASSISTANT.md`](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/FIRST-ASSISTANT.md)).

> [!NOTE]
> Все релизы glitchOS подписываются единым приватным ключом для безопасных A/B OTA-обновлений без вайпа. При переходе со сторонней прошивки требуется чистая установка по инструкции из релиза.

---

## 📂 Исходный код

**Ветка устройства:** [`device/oneplus-6t-fajita`](https://github.com/cfifBOOM/glitchOS/tree/device/oneplus-6t-fajita) для OnePlus 6T / McLaren Edition. Она начата с `source-1.0.0` и не является каналом обновлений. POCO F7 Ultra остаётся в планах; установочного образа MintGlitchØS для него пока нет. Для новых устройств предполагается общая кодовая база с отдельными сборками, а не один ZIP для всех телефонов.

> [!IMPORTANT]
> **Экспериментальная ветка не является OTA-каналом.** Ветка [`experimental-patches`](https://github.com/cfifBOOM/glitchOS/tree/experimental-patches) предназначена для проверки изменений и может отличаться от релиза. Для установки используйте сборку из GitHub Releases и сверяйте её SHA-256 с записью в `fajita.json`. Наличие изменения в экспериментальной ветке не означает, что оно выпущено в OTA.

Ветка `main` содержит документацию, визуальные материалы и живую OTA-ленту [`fajita.json`](fajita.json).
Полный проверенный срез исходного кода (патчи ядра с `KernelSU-Next`, фреймворка/SystemUI/`DnsResolver`, приложение `ContourHome`, SELinux-политики, хост-тесты и сборочные скрипты) доступен на ветках релизов:

| Ветка / файл | Содержимое |
| :--- | :--- |
| [`source-1.0.0`](https://github.com/cfifBOOM/glitchOS/tree/source-1.0.0) | Актуальные исходники `1.0.0`: `vendor/contour`, `patches/` (вкл. ядро), `native/`, `tools/`, `tests/` |
| [`BUILDING.md`](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md) | Воспроизводимая сборка модулей и подписанной A/B OTA для `fajita` |
| [`FIRST-ASSISTANT.md`](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/FIRST-ASSISTANT.md) | Подключение и проверка локальной офлайн-модели `Qwen3.5-4B` |
| [`VALIDATION.md`](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/VALIDATION.md) | Журнал автотестов, подписей и проверок на OnePlus 6T |
| [`CHANGELOG.md`](CHANGELOG.md) | История всех версий glitchOS |

---

## 🗺️ Дорожная карта к `1.0.0`

- [x] Подписанные A/B OTA без потери данных для OnePlus 6T (`fajita`)
- [x] 2-страничный плиточный рабочий стол и 11 пиксель-лоченных поз с анатомическим морганием
- [x] Нативная двойная шторка (Dual Shade), плиточный Центр управления с % яркости и тёмная OLED-палитра
- [x] `priv-app` права, 17 системных действий помощницы и журнал отмены (`ActionJournal`)
- [x] Гибридный мозг (Cloud OpenAI-compatible API + локальная `Qwen3.5-4B` офлайн)
- [x] Проактивная забота (`CareEngine`) с уважением согласия в режиме уединения (`0.11.1`)
- [x] Нативный `O(1)` hosts-блокер рекламы в `DnsResolver` и раздача VPN без рута
- [x] Полный ребрендинг `glitchOS`, деблоат 16 приложений, Brave + минимальный Google Play
- [x] **`KernelSU-Next v3.4.2`** встроенный прямо в ядро 4.9.337 (переживает OTA, управление в `Настройки → Система → glitchOS`)
- [x] Финальная бесшовная OLED-бутанимация `v4` без рамки
- [x] Стабильный релиз **`glitchOS 1.0.0`** с живой OTA-доставкой «по воздуху»

### 📱 Устройство и планы

| Устройство | Кодовое имя | Статус |
| :--- | :--- | :--- |
| **OnePlus 6T / McLaren Edition** | `fajita` | Стабильный релиз `1.0.0` · живая OTA |
| **POCO F7 Ultra** | *следующая цель* | Планируется перенос после обкатки `1.0.0` |
| **Экосистема MintGlitchØS** | ПК / Ноутбук / Часы / VR | Дальние планы |

---

## 💛 Поддержать разработку

**MintGlitchØS** — личный некоммерческий open-source проект. Платных подписок и закрытых функций не планируется; поддержка полностью добровольная.

<div align="center">

[![Поддержать разработку](https://img.shields.io/badge/DonationAlerts-Поддержать%20разработку-FF8C00?style=for-the-badge&logo=heart&logoColor=white)](https://www.donationalerts.com/r/cfifboom)

</div>

---

## 🌐 English Overview

**MintGlitchØS** (MintGlitchOS) is an experimental, open-source **Android 15 (AOSP)** operating system crafted for the **OnePlus 6T / McLaren Edition (`fajita`)**. Instead of layering third-party workarounds on top of stock Android, MintGlitchØS integrates its interface, AI assistant, privacy tools, kernel-level root/module support, and system actions natively across the kernel, `SystemUI`, `frameworks/base`, `DnsResolver`, SELinux, and signed non-wiping A/B OTAs.

- **Living Hybrid AI Assistant:** Cloud OpenAI-compatible brain with automatic offline fallback to on-device **Qwen3.5-4B** (`llama.cpp`), 11 pixel-locked animated poses with 4-stage anatomical blinking, subtle visual glitch effects, and strict respect for user privacy & quiet mode.
- **17 Native System Actions + Undo Journal:** Privileged system control over alarms, timers, reminders, DND, Wi-Fi, Bluetooth, brightness, flashlight, ringer, battery saver, hosts AdBlock, Private DNS, VPN tethering, app launching, screen time, and notification summaries (with prompt-injection protection) — every reversible action is logged in `ActionJournal`.
- **Proactive Care (`CareEngine`):** Night DND & bedtime nudges, automatic battery saver at 15%, screen-time awareness, and morning briefs.
- **KernelSU-Next v3.4.2 & Modules in System Settings:** Built directly into Linux 4.9.337 (survives A/B OTAs, hidden via `kernel_umount`, supports Magisk/KSU modules) with one-tap management from Android Settings (`System → glitchOS`).
- **Windows Mobile-Inspired Tile UI & Native Dual Shade:** 2-page finger-following tile launcher (`SwipePanel`), split notification shade / tile-styled Control Center with brightness %, native OLED dark palette, and frameless OLED bootanimation `v4`.
- **Clean & Fast Networking:** Native `O(1)` hosts AdBlock inside `DnsResolver` (SELinux Enforcing), VPN hotspot tethering, 16 stock apps debloated, built-in Brave & minimal Google Play.

Latest signed build: [**`glitchOS 1.0.0`**](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0) · Source snapshot: [**`source-1.0.0`**](https://github.com/cfifBOOM/glitchOS/tree/source-1.0.0) · Full history: [**`CHANGELOG.md`**](CHANGELOG.md).
