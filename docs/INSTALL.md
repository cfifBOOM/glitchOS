# Before installing MintGlitchØS

**English** · [Русская версия](#русский)

> **Release 2.0.0 is for the OnePlus 6T and OnePlus 6T McLaren Edition only.** Their device codename is `fajita`. If your model does not match or you're unsure, do not flash the ZIP. There is no build for the POCO F7 Ultra or other phones.

## Three checks before installing

1. **Device.** On the phone, open **Settings → About phone**. This package is for the **OnePlus 6T**, not the OnePlus 6, 7/7T or a POCO phone. A filename or a similar-looking phone is not a substitute for checking the model.
2. **File.** Under **Assets** on the [2.0.0 release page](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v2.0.0), download `MintGlitchOS-2.0.0-20261223_101957-fajita.zip` and its `.sha256` file. **Source code** archives are not installable. Do not use the ZIP if the checksum differs.
3. **Upgrade or first install.** Back up your data. If a compatible `glitchOS` or `MintGlitchØS` build is already installed on your OnePlus 6T, use the built-in Updater with signature verification enabled. After booting into `2.0.0` from `1.x`, **unlock Android once** with your PIN, pattern, or password so the unified Recovery lock (`recovery_lock.v2`) is written. Do not import this as a regular update from stock firmware or another ROM: a first install is a separate procedure and may wipe your data.

**Stop before flashing if the installer reports a device, signature or compatibility error.** Do not remove any checks or follow instructions meant for a different phone. For help, [open an issue](https://github.com/cfifBOOM/glitchOS/issues) with your phone model, current firmware and the installer's error. Leave out personal data and tokens.

## What was checked in the published ZIP

The published 2.0.0 A/B OTA declares `pre-device=OnePlus6T` (`Android 15 / SDK 35`, `23` partitions, whole-package and payload signatures verified against the release OTA certificate, and verified live on OnePlus 6T `fajita` slot `_a` under `SELinux Enforcing`). The `pre-device` field is an OTA installation precondition in [Android's documentation](https://source.android.com/docs/core/ota/tools). We did not attempt to flash an incompatible phone and have not verified how third-party recoveries handle this package.

[Back to the project](../README.md)

---

## Русский

> **Релиз 2.0.0 только для OnePlus 6T и OnePlus 6T McLaren Edition.** Кодовое имя проекта для этого устройства — `fajita`. Если модель не совпадает или вы не уверены в ней, не устанавливайте ZIP. Сборок для POCO F7 Ultra и других телефонов пока нет.

### Три проверки до установки

1. **Модель.** На самом телефоне откройте «Настройки → О телефоне». Нужен **OnePlus 6T**, не OnePlus 6, 7/7T или POCO. Имя файла и внешнее сходство не заменяют проверку модели.
2. **Файл.** У [релиза 2.0.0](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v2.0.0) скачайте из **Assets** пакет `MintGlitchOS-2.0.0-20261223_101957-fajita.zip` и его `.sha256`. Архивы **Source code** не предназначены для установки. Если контрольная сумма не совпала, скачанный пакет не используйте.
3. **Сценарий.** Сделайте резервную копию. На уже установленной совместимой `glitchOS` / `MintGlitchØS` для OnePlus 6T используйте штатный Updater и проверку подписи. После первой загрузки в `2.0.0` с версии `1.x` **один раз разблокируйте экран Android** вашим PIN, паролем или рисунком, чтобы записалась единая защита Recovery (`recovery_lock.v2`). Если у вас штатная или другая прошивка, не импортируйте ZIP как обычное обновление: это отдельный сценарий, который может стереть данные.

**Ошибка модели, подписи или совместимости = остановиться до прошивки.** Не удаляйте проверку из ZIP и не продолжайте по общей инструкции для другого телефона. Если нужен разбор ошибки, [создайте баг-репорт](https://github.com/cfifBOOM/glitchOS/issues) с моделью, текущей прошивкой и сообщением установщика; не прикладывайте токены и личные данные.

### Что проверено у опубликованного ZIP

Внутри опубликованного `2.0.0` записано ограничение `pre-device=OnePlus6T`, пакет типа full A/B (`Android 15 / SDK 35`, `23` раздела, проверены обе подписи ZIP и `payload.bin`, а также живая работа на OnePlus 6T `fajita` в слоте `_a` под `SELinux Enforcing`). Поле `pre-device` задаёт предусловие для штатной установки OTA ([документация Android](https://source.android.com/docs/core/ota/tools?hl=ru)). Намеренная установка этого файла на несовместимый телефон не проводилась; это не подтверждение поведения сторонних рекавери и не причина обходить их предупреждения.

[На главную](../README.ru.md)
