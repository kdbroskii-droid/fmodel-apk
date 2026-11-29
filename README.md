# FModel Mobile

An Android companion for browsing Unreal Engine game containers from a PS4 over a read-only FTP connection.

## Current project status

This repository starts the Android app foundation. The first milestone is a read-only PS4 FTP browser that scans selected application directories for `.pak`, `.utoc`, and `.ucas` files and groups findings by game folder. It does not upload, rename, delete, or modify console files.

## Planned milestones

1. Android connection screen (host, port, username, password, start directory).
2. Read-only FTP directory listing and recursive container scan with depth/file limits.
3. Results grouped by app folder, with paths, sizes, and container types.
4. Asset/container parsing for supported Unreal Engine versions and formats.
5. Metadata export to JSON, TXT, and CSV; supported preview/export formats as parsers are added.

## Important limitations

- FTP only exposes files and folders the console's FTP service makes visible to the connected account.
- Game names/title IDs may need an SFO metadata reader; folder names are used as a fallback.
- Encrypted or unsupported containers are reported as such. The app does not bypass encryption or access controls.
- This is an early development scaffold, not a ready-to-install APK.

## Build

Open the project in Android Studio and let Gradle sync. Build the `app` configuration for an Android device.
