<div align="center">

# 🧹 CacheSweep

**A small, fast cache cleaner for rooted Android devices**

![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF?logo=kotlin&logoColor=white)
![Root](https://img.shields.io/badge/Root-required-E11D48)

[**Download the latest APK**](https://github.com/abubokor-rio/Cache-Wiper/releases/latest)

</div>

<p align="center">
  <img src="https://raw.githubusercontent.com/abubokor-rio/Cache-Wiper/main/screenshots/Lite.jpg" width="32%">
    <img src="https://raw.githubusercontent.com/abubokor-rio/Cache-Wiper/main/screenshots/Dark.jpg" width="32%">
    <img src="https://raw.githubusercontent.com/abubokor-rio/Cache-Wiper/main/screenshots/Custom.jpg" width="32%">
</p>

## ✨ Features

- **One-tap Cache Clean**, followed by an automatic re-scan
- **ART/Dalvik cache** cleaning as a separate option
- **FSTRIM** to trim unused storage blocks
- **Custom paths** to add your own folders or files
- Meter shows **cache found**, then your **total cleaned** for 5 seconds after each clean
- Reboot button with confirmation
- Light and dark themes
- No ads, no internet permission

## 📁 Custom paths

1. Tap the **Custom Paths** tile at the bottom.
2. Tap **+ Add path**, enter a full path such as `/sdcard/MyFolder/cache`, then tap **Save**.
3. The app scans again and lists each path with its size under **Cache Clean**.
4. Tick the paths you want to clean, then tap **Clean cache**.

New paths are ticked by default. Tap **×** in the editor to remove one. For a folder, its contents are deleted and the folder stays. A file is deleted.

Wildcards and a set of sensitive locations (such as `/system`, `/data/data`, the internal storage root, `DCIM` and `Download` themselves) are rejected. **This protection cannot catch every dangerous path, so check each one carefully.**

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
| Custom paths | Only the ones you tick |

## ⚠️ Read before using

- **Cleaning starts immediately, without confirmation. Deleted files cannot be recovered.**
- Cache Clean erases app usage history. It can also remove a pending system update or other files stored in `/cache`.
- Reboot right after cleaning the ART/Dalvik cache. The next boot may be slow.
- Use at your own risk, and back up important data first.

## 🙏 Acknowledgement

Inspired by the functionality of Easy Cache Wiper. CacheSweep is an independent project and is not affiliated with it.
