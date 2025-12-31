# LocalFolderDownloader

LocalFolderDownloader is a simple **Android + Windows LAN file transfer tool** that lets you browse and download files or folders from a Windows PC directly on your Android phone.

No cables. No internet. No technical setup.

---

## Features

### Android App
- Browse PC folders over LAN
- Download single files with progress
- Download entire folders  
  - Preserves folder structure  
  - Per-file progress  
  - Folder progress (X / TOTAL)
- Cancel downloads safely (cleans partial files)
- Rename & delete files/folders
- Uses SAF (DocumentFile)
- No background services, no dialogs

### Windows Server
- One-time installer
- No Python required
- Right-click inside **any folder**
- Click **“Start LocalFolderDownloader Server”**
- Server starts using that folder as root
- Console shows IP and address for Android app
- Automatic firewall rule (port 8888)

---

## Downloads

You can find ready-to-use files in the repository root or in **GitHub Releases**:

- **LocalFolderDownloaderInstaller.exe** → Windows server installer  
- **LocalFolderDownloader.apk** → Android app

---

## How to Use

### On Windows (PC)
1. Install `LocalFolderDownloaderInstaller.exe`
2. Open any folder
3. Right-click → **Start LocalFolderDownloader Server**
4. Keep the console window open

### On Android
1. Install `LocalFolderDownloader.apk`
2. Connect phone and PC to the same Wi-Fi
3. Enter the IP shown in the PC console
4. Browse and download files

---

## Requirements
- Windows 10 / 11
- Android device on the same local network
- No internet connection required

---

## Project Structure

```
/
├── LocalFolderDownloader.apk
├── LocalFolderDownloaderInstaller.exe
├── Android/                 # Android app source
└── PC side Server/          # Python server source
```

---

## License
This project is for personal and educational use.
