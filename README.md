# MintGlitchØS

**Экспериментальная прошивка Android 15 для OnePlus 6T на базе LineageOS 22.2.** В центре системы — Мята: помощница с локальной моделью, системными командами и собственным интерфейсом.

[**Скачать релиз 1.0.0**](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0) · [Перед установкой](docs/INSTALL.md) · [Инструкция по сборке](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md) · [Журнал изменений](CHANGELOG.md)

> ZIP выпущен для **OnePlus 6T / 6T McLaren Edition**, кодовое имя **`fajita`**. Для **POCO F7 Ultra и других телефонов** сборок MintGlitchØS пока нет. Не устанавливайте этот ZIP на другое устройство.

## Что есть в версии 1.0.0

- **Мята.** Диалог, локальная модель Qwen3.5‑4B и опциональный облачный режим. Подключение локальной модели описано [отдельно](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/FIRST-ASSISTANT.md).
- **Системные действия.** Будильники, таймеры, яркость, «Не беспокоить» и другие команды. Для поддерживаемых обратимых действий есть журнал отмены.
- **Свой интерфейс.** Плиточный домашний экран, раздельные уведомления и Центр управления, тёмная OLED-палитра.

![Интерфейс и помощница в сборке для OnePlus 6T](assets/visual-showcase.png)

## Перед установкой

1. Убедитесь, что у вас **OnePlus 6T (`fajita`)**, и сделайте резервную копию данных.
2. Откройте [страницу релиза 1.0.0](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0). Скачайте именно ZIP прошивки и файл SHA‑256 из раздела **Assets**, не архив **Source code**.
3. Сверьте SHA‑256 и прочитайте [памятку по установке](docs/INSTALL.md). **Если установщик сообщает о несовместимом устройстве или подписи, остановитесь. Не обходите проверку.** Обновление уже установленной прошивки и первая установка со сторонней системы — разные сценарии.

У выпущенной сборки сохранены прежние имя **glitchOS**, адрес репозитория и [лента OTA](fajita.json). **MintGlitchØS** (ASCII: **MintGlitchOS**) — новое имя проекта; оно ещё не означает, что опубликован новый образ.

## Исходники и статус

| Где | Для чего |
| --- | --- |
| [Снимок `source-1.0.0`](https://github.com/cfifBOOM/glitchOS/tree/source-1.0.0) | Исходники опубликованной сборки; [журнал проверок](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/VALIDATION.md) |
| [Ветка `device/oneplus-6t-fajita`](https://github.com/cfifBOOM/glitchOS/tree/device/oneplus-6t-fajita) | Разработка для OnePlus 6T от снимка 1.0.0; не канал обновлений |
| [`experimental-patches`](https://github.com/cfifBOOM/glitchOS/tree/experimental-patches) | Эксперименты; изменения отсюда не считаются выпущенными |
| [Архитектура и планы](docs/ARCHITECTURE.md) | Как связаны Мята, интерфейс и системные компоненты; что пока не готово |

На главной ветке находятся документация и публичная лента OTA. POCO и связывание устройств пока в планах. Сообщить о баге можно через [Issues](https://github.com/cfifBOOM/glitchOS/issues): укажите модель телефона, версию и шаги, но не прикладывайте токены, личные переписки и необработанные логи.

## English

**MintGlitchØS** is an experimental Android 15 ROM based on LineageOS 22.2 for **OnePlus 6T / 6T McLaren Edition (`fajita`)**. It includes a tile launcher and a system assistant with local model support. [Release 1.0.0](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0) · [Build guide](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md). Do not flash this ZIP on other devices.
