# MintGlitchØS

**English** · [Русская версия](README.ru.md)

**An experimental Android 15 ROM for the OnePlus 6T, based on LineageOS 22.2.** At its core is Myata (Мята), an assistant with a local model, system commands and its own interface.

[**Download release 2.0.0**](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v2.0.0) · [Before installing](docs/INSTALL.md) · [Build guide](https://github.com/cfifBOOM/glitchOS/blob/source-2.0.0/BUILDING.md) · [Changelog](CHANGELOG.md) · [Support with a donation](https://www.donationalerts.com/r/cfifboom)

> **Supported devices: OnePlus 6T and OnePlus 6T McLaren Edition (`fajita`) only.** No builds are available for the POCO F7 Ultra or other phones. Do not flash this ZIP on another device.

## What's in 2.0.0

- **Myata & local AI.** Local `Qwen3.5-4B` by default, optional `Qwen3.5-9B Q3_K_M` on 10 GB RAM with cooperative `SystemGuard` background cache trimming (protecting pinned Recents, active services, and Termux), encrypted `AndroidKeyStore` AES/GCM cloud keys, hardened LAN/HTTPS checks, and unlinked-pipe XML screen context with OTP filtering. See the [local model setup guide](https://github.com/cfifBOOM/glitchOS/blob/source-2.0.0/FIRST-ASSISTANT.md).
- **Obsidian UI & system fonts.** Two-column Settings home, redesigned Control Center (`2×2` connectivity square, media player, per-app mixer, mint sliders, Myata card, and show-screen tile), selectable **MintDot** (Cyrillic/Latin/`Ø`) and **MintCut** fonts, while preserving the existing tile home screen and Recents gestures.
- **Root & Security (SELinux Enforcing).** Live `None ↔ KernelSU-Next v3.4.2` switching via `/product/bin/ksud`, isolated headless Recovery (`Mint41`, no menu/Wipe/ADB) for Magisk install/restore while keeping running Android `boot_block_device` writes denied, and a unified Lockscreen + Recovery lock (`MG2`, PBKDF2-HMAC-SHA256, 200,000 iterations, `recovery` in `SELinux Enforcing`).

![The interface and assistant in the OnePlus 6T build](assets/visual-showcase.png)

## Before installing

1. Confirm that your phone is a **OnePlus 6T (`fajita`)** and back up your data.
2. On the [2.0.0 release page](https://github.com/cfifBOOM/glitchOS/releases/tag/fajita-v2.0.0), get `MintGlitchOS-2.0.0-20261223_101957-fajita.zip` and its `.sha256` file from **Assets**, not **Source code**.
3. Verify the SHA-256 and read the [installation notes](docs/INSTALL.md). **Stop if the installer reports a device or signature mismatch. Do not bypass these checks.**
4. **Upgrading from `1.x`:** after booting into `2.0.0`, unlock Android once with your PIN/pattern/password so the unified Recovery lock record (`recovery_lock.v2`) is written.

The project is published under **MintGlitchØS** (ASCII: **MintGlitchOS**); the repository URL and public [OTA feed](fajita.json) remain unchanged so existing `1.0.0` and `1.x` installations can upgrade cleanly.

## Source and project status

| Where | What you'll find |
| --- | --- |
| [`source-2.0.0`](https://github.com/cfifBOOM/glitchOS/tree/source-2.0.0) | Source snapshot of release `2.0.0` and [validation notes](https://github.com/cfifBOOM/glitchOS/blob/source-2.0.0/VALIDATION.md) |
| [`source-1.0.0`](https://github.com/cfifBOOM/glitchOS/tree/source-1.0.0) | Frozen source snapshot of previous release `1.0.0` |
| [`device/oneplus-6t-fajita`](https://github.com/cfifBOOM/glitchOS/tree/device/oneplus-6t-fajita) | OnePlus 6T (`fajita`) development branch, not an update channel |
| [`experimental-patches`](https://github.com/cfifBOOM/glitchOS/tree/experimental-patches) | Experiments, not released features |
| [Architecture and roadmap](docs/ARCHITECTURE.md) | How Myata, the interface and system components fit together; what's still planned |

The main branch contains documentation and the public OTA feed. POCO support and cross-device integration are not released. To report a bug, use [Issues](https://github.com/cfifBOOM/glitchOS/issues) and include your phone model, version and reproduction steps. Do not attach tokens, private messages or raw logs.
