<div align="center">

<img src="docs/assets/neo-logo.jpg" width="128" alt="AEmulator Neo logo"/>

# AEmulator Neo

**A fork of [AEmulator Plus](https://github.com/somerandomusernam2/AEmulator-Plus) which is a fork of [AEmulator Sunset](https://github.com/drel4/AEmulator-Sunset) which is a fork of [AEmulator](https://github.com/uxazu/AEmulator) with mostly new customization and QoL features.

**🇬🇧 English** · [🇵🇱 Polski](docs/i18n/README.pl.md) 

</div>

---

AEmulator Neo boots a real Android 1.0–17 system image straight from a firmware file you already have. It translates the old ARM code with a patched QEMU, emulates the kernel’s binder, draws with your phone’s GPU and plays sound through Android’s audio stack - everything runs inside a normal app. This project was made almost entirely with the help of various AIs (and the original aemu with Opus 5.5).

## Features

- Import almost any firmware format: Android-x86 `.iso`, CWM/TWRP ZIP, Samsung Odin `.tar.md5`, Google factory `.tgz`, `system.img`, OTA `system.new.dat.br`, Motorola `.sbf`, sparse images, EDL images, Spreadtrum `.pac`, HTC `.nbh`, HTC `RUU.exe`, and many other formats
- Vendor skins work as shipped if compatible: HTC Sense, Samsung TouchWiz, MIUI, AOSP
- Hardware graphics through the GL bridge, sound, touch and multitouch, network with a modern TLS proxy
- Shared memory-card folder for APKs, music and photos
- **VM screen themes and theme editor**: the navigation bar and the frame around the guest screen follow a theme — Original, Sunset, Gingerbread 2.x, Honeycomb 3.x, Holo 4.x or Lollipop 5.x — or your own, made in an editor with a live preview (key shapes and size, bar/key/pressed/frame colours, glow and halo, floating or flat bar, frame picture, rounded screen corners). Themes can be shared as `.aetheme` files. App settings › Appearance › VM screen theme.
- **Add firmware menu**: an expandable FAB menu with **From file**, **Clone** and built-in browser shortcuts to AEmulator Forum, SamFW, SamSony, NeedROM and MiFirm; downloads are handed straight to the importer, and stray `info.txt`/`readme.txt` files in packages are ignored
- **Neo 3D home layout**: your devices as real 3D phone models (GLB) in a carousel, showing each firmware's last screen. Bundled model library plus importing your own GLB files, a saved model assignment per device, automatic model recognition from the firmware, **Fix model facing** and **Set screen area** editors
- **Firmware artifacts**: browse and export wallpapers, ringtones, notification and alarm sounds, the boot animation and fonts straight from an imported firmware, without booting it
- **Historical benchmark**: every completed boot records its boot time (and time to the end of the boot animation); compare devices on one screen with best/average/last times and a chart
- **Time Capsule**: pick a date per device and the guest's HTTP traffic is served from the Wayback Machine snapshot closest to that date (HTTPS is not intercepted)
- **Phone on your desk (AR)**: place the device's 3D model on a real desk with ARCore, on a virtual stand, with the live VM screen on it — move it, rotate it, tap the model's screen
- **Device settings categories**: guest screen, performance, network, hardware & sensors, system, radio, device identity, advanced, controls and data — with search
- **VM tabs**: a hideable tab bar (home button always on the left) with up to 4 open devices; on this branch only the visible device runs and the others are paused until you open their tab (true multitasking lives on the `neo-multitasking` branch)
- **Minigames**: nine playable Bugdroid games (Geometry Droid, Angry Droids, Brick Blast, Tetramino, Pool, Jump Droid, Arkanoid, 2048 and Droid Repeaters) from the top bar and the boot screen, so waiting for a boot is less boring; they close themselves once Android has booted, and records are saved
- **App styles**: Material 3 Expressive, Honeycomb or **OneAEmu** — real One UI components from the OneAEmu project, in light and dark mode
- Snowfall on the home screen in December
- Material 3 Expressive interface in 19 languages
- Free and open source (GPL-3.0)

## Quick start

1. Download the APK from [Releases](https://github.com/carbusterrs/AEmulator-neo/releases) and install it.
2. Open AEmulator Neo → **Add firmware** and pick the file. Import takes a few minutes.
3. Press **Start**. The first boot is slower: the system optimises its apps.
4. Use the ⋮ menu for volume, power button and logs; the ⚙️ button opens app settings and language.

## Requirements

- Android 8.0+ on a 64-bit ARM phone (arm64-v8a)
- About 500MB–8 GB of free space per firmware
- A Snapdragon SoC is recommended, other should also work tho

## Credits

[OneAEmu](https://github.com/chemusqui1/AEmulator) by chemusqui1 — the OneAEmu app style in Settings › Appearance › Style uses OneAEmu's real One UI components and theme code, copied under GPL-3.0 (see docs/oneaemu-style.md), on the SESL libraries by tribalfs. Thank you!

The bundled Neo 3D phone models are third-party works (mostly CC-BY; the Galaxy S22 Ultra model is CC-BY-NC) — see [NOTICE.md](NOTICE.md) for authors and licenses.

[HoloHCL](https://github.com/TheTechnoLegacy/HoloHCL) - I didn't actually used the theme, but I was inspired to add the Honeycomb theme by it, so I don't have do credit it, but it's great so i'll credit it anyways.

## License

GPL-3.0. Android, trademarks and firmware belong to their owners.

See [dated modification notices](NOTICE.md) and the [outstanding source/licensing audit](docs/license-audit.md). The GPL label is not a certification that every bundled prebuilt has complete matching source.
