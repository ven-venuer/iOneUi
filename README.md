<div align="center">

<img src="docs/assets/orvex-studio.jpg" width="128" alt="Orvex Studio" style="border-radius:28px" />

# iOneUi 7

**Fluid, physics-based motion for One UI 7.**
iOneUi ported to Samsung One UI 7: a refined LSPosed module that brings Genie-style app transitions, spring dynamics, and depth-aware wallpaper motion to One UI Home.

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg?style=for-the-badge)](LICENSE)
[![Platform](https://img.shields.io/badge/Android-15%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#-requirements)
[![LSPosed](https://img.shields.io/badge/LSPosed-Module-8A2BE2?style=for-the-badge)](#-installation)
[![Telegram](https://img.shields.io/badge/Telegram-Orvex__Studio-2AABEE?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/Orvex_Studio)

</div>

---

## ✨ Overview

iOneUi reimagines how apps open and close on One UI. Instead of stock linear transitions, every motion is driven by a **spring physics engine**: windows stretch, pinch, and tilt toward the icon they came from, then settle with natural, interruptible motion that follows your finger.

Everything is tunable from a clean, modern settings app, with no restart required.

<div align="center">

<img src="docs/assets/demo.gif" width="260" alt="iOneUi Genie transition demo" />

*Genie open and close on One UI Home.*
[▶ Watch the full-quality video](docs/assets/demo.mp4)

</div>

---

## 🎬 Features

### 🧞 Genie App Transitions
- **Two motion engines.** Choose between the **CPI Genie engine** (a coupled 3-row spring deformation) and the **ba31k iOS 27 engine**.
- **Open and close, independently.** Enable the effect for app launch, for close and swipe-to-home, or both.
- **True mesh deformation.** Row-spring mesh warping gives the window a physical, liquid feel as it funnels into the icon.
- **Droplet corner morph.** Window and icon corners inflate into a liquid capsule near the icon, then relax.
- **Curved arc trajectory.** Windows travel along a natural arc rather than a straight line.
- **Swipe bounce.** Underdamped spring response when you swipe an app home.

### 🔓 Lock Screen Unlock Animation
- Smooth, spring-driven reveal when unlocking the device.
- **Unlock into an open app.** A continuous transition that carries you from the lock screen straight into the app.

### 🖼️ Home Icons & Wallpaper
- **Wallpaper depth zoom.** The wallpaper scales and shifts with parallax as apps open and close.
- **Icon choreography.** Workspace icons scale and return in sync with the app window.
- **Shaped blur backdrop.** The desktop blur follows the animating window shape.
- **Sync curve and timing.** Lock icon and wallpaper motion to the app animation, or tune each separately.

### 🛡️ Stability & Responsiveness
- **Interruption-safe.** Grab, reverse, or cancel an animation mid-flight and it re-targets smoothly.
- **Hot-path optimizations.** Reduced allocations and overhead in the animation loop.
- **Adaptive frame pacing.** Display-aware pacing that follows your panel's refresh rate (up to 120 Hz).

### 🚪 App Exit Without a Home Icon
- Apps with no launcher icon (for example, opened from a notification or a link) close with a **centered shrink** instead of a jarring stock exit.
- Configure end scale, end shape, screen ratio, and center position.

### 🕘 Recent Apps
- Recents transitions are detected and handled correctly, so the effect never fights the Recents UI.
- This feature uses code from **@Alizabp**. See [Credits](#-credits--acknowledgements).

### 🎛️ Modern Settings App
- Clean, adaptive UI with light and dark mode.
- Fine-grained controls for stiffness, damping, speed, duration, and geometry, plus a live preview.
- One-tap reset to defaults for every section.
- Built-in **Test Open** and **Test Close** actions.

---

## 📋 Requirements

| Requirement | Details |
|---|---|
| **Device** | Samsung device running One UI |
| **Android** | 15 or later (API 35+) |
| **Framework** | [LSPosed](https://github.com/LSPosed/LSPosed) |
| **Root** | Required by LSPosed |

**Module scope** (select both in LSPosed):

| App | Package |
|---|---|
| One UI Home | `com.sec.android.app.launcher` |
| System UI | `com.android.systemui` |

---

## 📲 Installation

1. Install the iOneUi 7 APK.
2. Open **LSPosed → Modules** and enable **iOneUi**.
3. Select **One UI Home** and **System UI** in the module scope.
4. Reboot, or restart the scoped apps.
5. Open iOneUi 7. The status card should read **Module active**.

> [!TIP]
> If the status shows **Module inactive**, confirm the scope is set correctly and the module is enabled in LSPosed.

---

## 🛠️ Building from Source

**Prerequisites:** JDK 17, Android SDK (API 36), and the Android Gradle Plugin version declared in `gradle/libs.versions.toml`.

```bash
# Clone
git clone <your-repository-url>
cd iOneUi-OneUI7

# Debug build
./gradlew assembleDebug

# Release build (optional signing, see below)
./gradlew assembleRelease
```

**Release signing (optional).** Create a `release.properties` file in the project root:

```properties
storeFile=release.keystore
storePassword=<your-store-password>
keyAlias=<your-key-alias>
keyPassword=<your-key-password>
```

> [!WARNING]
> Never commit your keystore or `release.properties`. Add both to `.gitignore`.

The Xposed API JAR is expected at `app/libs/xposed-api-82.jar` (compile-only).

---

## 🧱 Project Structure

```text
app/src/main/java/io/orvex/oneui/
├── settings/            # Settings app (UI, preferences, provider)
└── xposed/
    ├── Entry.java       # Module entry point
    ├── genie/           # Genie motion engines & geometry
    ├── hooks/           # Home, SystemUI & transition hooks
    └── util/            # Frame pacing utilities
```

---

## 👩‍💻 For Developers

iOneUi is free software, and contributions and reuse are welcome. If you use **any part** of this project's code, approach, or build method in your own work, you must:

1. **Credit Orvex Studio** visibly in your README and/or about screen, with a link to [t.me/Orvex_Studio](https://t.me/Orvex_Studio).
2. **Keep all copyright and license notices** intact in every file you reuse.
3. **License your work under GPL-3.0** and publish the corresponding source code.
4. **Mark your changes** so it is clear what was modified.

Suggested attribution:

```text
Based on iOneUi by Orvex Studio (https://t.me/Orvex_Studio), licensed under GPL-3.0.
```

> [!IMPORTANT]
> The **Recent Apps** feature uses code by **@Alizabp**. If you reuse that part, credit **@Alizabp** as well.

---

## 🙏 Credits & Acknowledgements

| Contributor | Contribution |
|---|---|
| **Orvex Studio** | iOneUi: project design, integration, settings app, and development |
| **Kostubet** and the CPI community | [CPI-Kostubet-Edition](https://github.com/Kostubet/CPI-Kostubet-Edition): Genie engine and frame pacing foundations (GPL-3.0) |
| **ba31k** | iOS-style Genie motion engine |
| **@Alizabp** | Code used in the **Recent Apps** feature |
| **LSPosed** | The framework that makes this module possible |

See [`NOTICE.md`](NOTICE.md) for full attribution details.

---

## 📣 Community

Updates, early builds, and support are posted on Telegram.

[![Join on Telegram](https://img.shields.io/badge/Join_on_Telegram-@Orvex__Studio-2AABEE?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/Orvex_Studio)

---

## ⚖️ License

Copyright © 2026 Orvex Studio.

This program is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** as published by the Free Software Foundation. It is distributed in the hope that it will be useful, but **without any warranty**. See [`LICENSE`](LICENSE) for details.

<div align="center">

<sub>Crafted with care by <b>Orvex Studio</b></sub>

</div>
