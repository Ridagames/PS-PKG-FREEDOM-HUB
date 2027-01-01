# PkgViewer reader integration — Android audit

Date: 2027-01-01

## Objective

Use the PkgViewer reader architecture as the reference for package-tree traversal in PS PKG Freedom Hub. The Android app must not depend on the Windows PkgViewer executable or its desktop UI. The reader must run locally against the selected SAF source; package bytes and user-supplied keys must never be uploaded.

## Upstream PkgViewer inspected

Repository: https://github.com/pearlxcore/PkgViewer
Inspected revision: `4ed0135bd1f678ddd03922205e7d36bcb1f2f33b`

Its advertised container coverage is:
- PS4 `.pkg`
- PS5 `.pkg`
- `.ffpfsc`
- `.ffpkg` (UFS2)
- `.exfat`

The core project targets `net10.0-windows` and references PS4PKGTool.Core and PS5PKGTool.Core. It is not a drop-in Android library. Porting the core readers or exposing an Android-compatible native bridge is required; copying the desktop executable or UI is not an integration.

## Reader map from PkgViewer

| Format | PkgViewer reader path | Main responsibility |
|---|---|---|
| PS4 PKG | `Ps4PackageBackend` / `Ps4PackageSession` | Orbis package listing, flatten Image0/Sc0 logical paths, retain real paths for reads |
| PS5 PKG | `Ps5PackageBackend` / `SonyPackageGameFileSystem` | CNT + inner PFS content, merge readable metadata entries, preserve origin and file access |
| FFPFSC | `FfpfscGameReader` / `FfpfscGameFileSystem` | Open PFSC container, resolve inner image and expose its file tree |
| FFPKG | `ReadFfpkg` / `FfpkgGameFileSystem` | Walk UFS2 directories and stream files |
| exFAT | `ReadExfatImage` / `FilesystemImageGameFileSystem` | Locate/open exFAT volume, walk FAT and NoFatChain streams, expose files |

PkgViewer also uses PS4PKGTool.Core and PS5PKGTool.Core; these dependencies must be reviewed independently before any source is ported. Preserve attribution and license notices.

## Current Freedom Hub path (verified on this branch)

Branch: `fix/v2.2.0-unified-screen-and-audit`
HEAD at audit start: `3f8e90535885769796d92cd201ab4f5252e0efcc`

- `PkgInspectorActivity` calls `DumpForgeInspector.inspectFile()` for a selected package/image, then converts the returned `files` and `emptyDirs` into the UI tree.
- `DumpForgeInspector.inspectFile()` calls the native `NativeEngine.inspectRemote()` (except the dedicated PS3 NPDRM route).
- `NativeEngine.inspectRemote()` calls `ps5_dump_forge_core::inspect()`.
- The pinned Dump Forge core has source-tree branches for PS4 PKG, PS5 PKG, FFPFS, FFPFSC, FFPKG and exFAT. Its inspection result includes both file paths and empty directories.
- `OtherFormatInspector` is a fallback when the primary native inspection returns null/fails. Its FFPKG, FFPFS and exFAT paths primarily validate metadata/geometry; they do not constitute a complete replacement tree reader.
- FFPFS currently receives an additional directory-index pass through `PfsInPlaceEditor.listDirectories()`; failures are surfaced as findings.

Therefore the current app is not yet using PkgViewer as its tree reader. However, it is also incorrect to say Dump Forge only reads metadata: the primary Dump Forge inspection path can construct a full source tree for the formats listed above. The fallback path is the metadata-only path.

## Android integration constraints

- The app is Kotlin + JNI + Rust. No .NET Android runtime or C# binding layer is currently configured.
- The PkgViewer desktop project cannot be referenced directly from the existing Gradle application.
- Do not silently relabel Dump Forge calls as PkgViewer. A PkgViewer-compatible reader must be a real implementation, with distinct source files/API and format-specific tests.
- Keep Dump Forge 0.7.3 pinned and available for its existing complementary functions during v2.2.0.
- Keep PS3 NPDRM on its dedicated reader path unless/until a PkgViewer-compatible PS3 reader is independently integrated and validated. The inspected pearlxcore PkgViewer backend list does not include PS3.
- Do not claim retail/protected content is readable without the required legitimate keys and supported access path. Unreadable entries must remain visible with a reason; never silently drop them.

## Implementation sequence

1. **Define the Android reader contract**: one local source abstraction with stat/list/read-range, cancellation, strict exact-read checks, explicit file/directory/symlink/special-entry states, findings, and empty-directory support.
2. **Port/adapt UFS2 (FFPKG)** from PkgViewer's UFS2 volume reader. Verify direct, single/double/triple-indirect mapping, fragments, directory records, cycles, duplicate paths, empty files and empty directories. Stream file ranges; do not allocate whole large files.
3. **Port/adapt exFAT**: MBR/GPT partition discovery, boot-region validation, FAT chains, NoFatChain, ValidDataLength zero-fill, allocation bitmap and fragmented files/directories.
4. **Port/adapt FFPFSC**: PFSC block index validation and bounded decompression, including raw blocks, compressed blocks, random reads across block boundaries and malformed tables.
5. **Port/adapt PS4 PKG**: entry table, Image0/Sc0 flattening, duplicate logical paths, protected entries, exact reads and extraction mapping.
6. **Port/adapt PS5 PKG**: FIH/CNT, PFS inner image, metadata/CNT merge, readable/encrypted entries, direct/indirect extents and exact range reads.
7. **Wire the PkgViewer-compatible reader as the Inspector's primary tree provider**; retain Dump Forge as a separate complementary engine, not as a hidden implementation substitute.
8. **Run fixture tests before changing the UI default**: known-good samples per format, empty/large/fragmented files, nested and empty directories, malformed geometry/tables, truncated sources, unreadable/protected entries, and byte-for-byte extraction verification.

## Completion criteria

A format is not marked integrated until its Android reader is wired into the Inspector, its full tree and range reads are tested against fixtures, and failures are surfaced in the UI. A metadata-only fallback must never be displayed as a complete tree. No build is launched by this audit; the user runs builds manually.
