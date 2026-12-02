# FModel Mobile

Android (Kotlin, Jetpack Compose) explorer for Unreal Engine games on a PS4 running GoldHEN, over a read-only FTP connection.

## What the app does

- **Connect:** GoldHEN FTP (default port 2121). Optional username and password. The password is never saved. IP, port and username can be remembered.
- **Browse:** folder listings on the PS4. Read-only.
- **Scan:** walks a chosen folder for `.pak`, `.utoc` and `.ucas` files and groups them into games. A game is the nearest parent folder with `sce_sys/param.sfo`. Title ID, name and version are read from that file.
- **Index:** reads the file list of each container straight from the archive over FTP, using ranged reads so multi-gigabyte files are never downloaded whole.
  - PAK: index versions 1 to 11, with encrypted-index support when an AES key is set.
  - IoStore (.utoc): directory index for version 1 to 9 containers.
  - Containers are indexed one at a time (configurable 1 to 4), largest first. Opening a game moves its containers to the front of the queue.
- **Browse indexed files:** a folder tree per game, with a details view for each file.
- **Save file (PAK):** copies a file's original bytes out of a `.pak` to your phone through the system file picker. Supports stored entries and zlib-compressed entries, and AES-encrypted entries when a key is set. Other compression methods are reported as unsupported.
- **Search:** typed words are matched against path words. Order does not matter, and typos are tolerated ("build stair" finds `buildplaceddown-stair`).
- **Export:** a game's file list as JSON, CSV or TXT, written through the system file picker.
- **Settings:** batch size, optional AES key (stored only on the device), and clearing saved data.

Everything shown in the app comes from the archives themselves. No game or asset names are hardcoded.

## What it does not do yet

- It does not decode asset contents. Textures, audio, models and other data are not converted to PNG, WAV or GLB.
- Saving works for `.pak` containers only. `.utoc`/`.ucas` (IoStore) files cannot be saved yet.
- Oodle, LZ4 and Gzip compression are not supported.
- Encrypted containers need a key that the user has legitimately obtained.

## Status

Compile errors are fixed from CI logs as they appear. Saving files is new and has not yet been tested against a real archive. Test it on one small `.pak`, then compare the saved file to the original.

## Read-only guarantee

The FTP layer only connects, logs in, lists directories, changes the restart offset (REST) and retrieves byte ranges (RETR). It has no upload, delete, rename, move or write commands. Do not add any.

## Build

Open the project in Android Studio and sync Gradle, or run the GitHub Actions workflow to produce a debug APK.
