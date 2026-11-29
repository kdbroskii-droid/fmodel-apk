# FModel Mobile

An Android-first companion for inspecting Unreal Engine game containers through a read-only FTP connection.

## Implemented in the current starter build

- Kotlin + Jetpack Compose Android application.
- FTP connection form with configurable host, port, username, password, and start directory.
- Read-only recursive directory scan.
- Detection of `.pak`, `.utoc`, and `.ucas` files.
- Results grouped by the first application-folder segment, with file paths and sizes.
- Search/filter across game folder, filename, and path.
- Staggered asset-load scheduler foundation: one container at a time, largest known files first, short batches with UI yields, and user-selected game priority.
- Scan depth and entry-count limits with warnings.
- No FTP upload, download, rename, delete, or file-write operations.

## Planned next milestones

1. Improve application identification (including parsing `param.sfo` metadata where available).
2. Add a game details screen that groups all discovered containers for one application.
3. Connect the staggered scheduler to an Android-compatible Unreal archive parser for supported PAK and IoStore formats. The scheduler is implemented as an engine-independent queue; actual parsing is not yet wired in.
4. Add asset-tree browsing, search, metadata inspection, and supported previews.
5. Export asset metadata to JSON, TXT, and CSV; add format-specific exports only when supported by the parser.
6. Add automated tests and verify builds on physical Android devices.

## Important limitations

- FTP only exposes paths visible to the FTP service and account.
- A folder name is a fallback label, not proof of a game's identity.
- Encrypted containers require keys and mappings that the user is authorized to use.
- PAK and IoStore support depends on the parser version, game version, mappings, and available codecs.
- This is an early development build, not a finished FModel replacement or a verified installable APK.

## Build

Open the project in Android Studio and allow Gradle to sync. Build the `app` configuration for an Android device, or run the repository's Android GitHub Actions workflow.
