# MintGlitchØS

**English** · [Русская версия](README.ru.md)

**An experimental Android 15 ROM for the OnePlus 6T, based on LineageOS 22.2.** At its core is Myata (Мята), an assistant with a local model, system commands and its own interface.

[**Download release 1.0.0**](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0) · [Before installing](docs/INSTALL.md) · [Build guide](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/BUILDING.md) · [Changelog](CHANGELOG.md) · [Support with a donation](https://www.donationalerts.com/r/cfifboom)

> **Supported devices: OnePlus 6T and OnePlus 6T McLaren Edition (`fajita`) only.** No builds are available for the POCO F7 Ultra or other phones. Do not flash this ZIP on another device.

## What's in 1.0.0

- **Myata.** Chat, a local Qwen3.5-4B model and an optional cloud mode. See the [local model setup guide](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/FIRST-ASSISTANT.md).
- **System controls.** Alarms, timers, brightness, Do Not Disturb and more. Supported reversible actions are recorded in an undo log.
- **Custom interface.** A tile-based home screen, separate notification and control panels, and a dark OLED palette.

![The interface and assistant in the OnePlus 6T build](assets/visual-showcase.png)

## Before installing

1. Confirm that your phone is a **OnePlus 6T (`fajita`)** and back up your data.
2. On the [release page](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v1.0.0), get the firmware ZIP and its SHA-256 file from **Assets**, not **Source code**.
3. Verify the SHA-256 and read the [installation notes](docs/INSTALL.md). **Stop if the installer reports a device or signature mismatch. Do not bypass these checks.** Updating an existing compatible installation is different from installing the ROM for the first time.

The published build still uses the **glitchOS** name and the existing [OTA feed](fajita.json). **MintGlitchØS** (ASCII: **MintGlitchOS**) is the project's new name, not a new firmware release.

## Source and project status

| Where | What you'll find |
| --- | --- |
| [`source-1.0.0`](https://github.com/cfifBOOM/glitchOS/tree/source-1.0.0) | Source snapshot of the published build and [validation notes](https://github.com/cfifBOOM/glitchOS/blob/source-1.0.0/VALIDATION.md) |
| [`device/oneplus-6t-fajita`](https://github.com/cfifBOOM/glitchOS/tree/device/oneplus-6t-fajita) | OnePlus 6T development branch, not an update channel |
| [`experimental-patches`](https://github.com/cfifBOOM/glitchOS/tree/experimental-patches) | Experiments, not released features |
| [Architecture and roadmap](docs/ARCHITECTURE.md) | How Myata, the interface and system components fit together; what's still planned |

The main branch contains documentation and the public OTA feed. POCO support and cross-device integration are not released. To report a bug, use [Issues](https://github.com/cfifBOOM/glitchOS/issues) and include your phone model, version and reproduction steps. Do not attach tokens, private messages or raw logs.
