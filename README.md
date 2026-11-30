<div align="center">

# 🧹 CacheSweep

**A small, fast cache cleaner for rooted Android devices**

![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)
![Root](https://img.shields.io/badge/Root-required-E11D48)

[**Download the latest APK**](https://github.com/abubokor-rio/Cache-Wiper/releases/latest)

</div>

## 📸 Screenshots

<div align="center">

<img src="https://raw.githubusercontent.com/abubokor-rio/Cache-Wiper/main/screenshots/Screenshot_20261130-223309148.jpg" width="280" alt="CacheSweep Light Theme"/>

<img src="https://raw.githubusercontent.com/abubokor-rio/Cache-Wiper/main/screenshots/Screenshot_20261130-223312182.jpg" width="280" alt="CacheSweep Dark Theme"/>

</div>

## ✨ Features

- **One-tap Cache Clean**, followed by an automatic re-scan
- **ART/Dalvik cache** cleaning as a separate option
- **FSTRIM** to trim unused storage blocks
- **Total cleaned** counter for cache
- Reboot button with confirmation
- Light and dark themes
- No ads, no internet permission

## 🗑️ What Cache Clean deletes

| Item | Location |
|---|---|
| Internal app cache | `/data/data/*/cache`, `/data/user_de/0/*/cache` |
| External app cache | `/data/media/0/Android/data/*/cache` |
| Temporary files | `/data/local/tmp` |
| System logs | `/data/log`, `/data/logger` |
| Crash reports | `/data/system/dropbox`, `/data/tombstones`, `/data/anr` |
| Gallery thumbnails | `/data/media/0/DCIM/.thumbnails` |
| Usage stats | `/data/system/usagestats` |
| Cache partition | `/cache` |

## ⚠️ Read before using

- **Cleaning starts immediately, without confirmation**
- Cache Clean erases app usage history. It can also remove a pending system update or other files stored in `/cache`.
- Reboot right after cleaning the ART/Dalvik cache. The next boot may be slow.
- Use at your own risk, and back up important data first.

## 📲 Installation

1. Root your device (for example, with Magisk).
2. Download the APK from [Releases](https://github.com/abubokor-rio/Cache-Wiper/releases) and install it.
3. Open CacheSweep, tap **Scan** and grant root access.

## 🙏 Acknowledgement

Inspired by the functionality of Easy Cache Wiper. CacheSweep is an independent project and is not affiliated with it.
