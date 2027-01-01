# FileFold

A Material You file explorer for Android 17, built for foldables.

FileFold is written in Kotlin with Jetpack Compose and Material 3. It targets
Android 17 (API 37) and runs on Android 11 (API 30) and newer.

## Features

**Home page**
- How full each storage volume is, with a shortcut to its storage usage.
- Categories: every image, video, audio file, document, archive or app on
  internal storage in one tap, plus Downloads and large files.
- The standard folders, your favourites and the trash, your network drives,
  and the files that changed in the last week.

**Split view and tabs**
- Two folders side by side (one above the other on a folded phone in
  portrait). Copy in one and paste in the other.
- **Drag tabs:** touch and hold a tab, then drag it to the far half of the
  screen to open it in split view, onto the other side to move it there, or
  along the strip to reorder. Dragging the last tab off one side closes that
  side.
- Or use the split button next to the tabs, or **Split view** in the menu.
  The handle between the two sides resizes them.
- The side you last touched is the one the top bar, menu and keyboard act on;
  it has a coloured outline. Back moves up a folder on that side.
- **Select what the other side lacks**, in the menu, compares the two folders. It
  selects what is only on this side and the files that are newer here, to copy
  and paste over. A folder that is on both sides is not looked into.
- Tabs and split view are restored when you open the app again.

**Organize with AI**
- **Organize with AI** in a folder's menu, or for the files you selected, suggests clearer names and folders.
  Every old and new name is shown first. Untick or rewrite what you do not like; nothing changes until you
  tap **Change**.
- **Undo** puts everything back. It stays in the folder's menu, also after FileFold was closed.
- Files are never deleted or overwritten, extensions stay, and files only move into folders inside the one
  they are in. Source code, databases and other files that programs find by name keep theirs.
- The AI is the model in [Tritomite](https://github.com/L0GIC0L/Tritomite), an app of its own, and runs on the
  phone. It gets names, dates and the beginning of documents (PDFs from Android 15 on), and cannot see what is
  in a picture. Files whose contents it does not know
  keep their names, and a name that says something not found in any of these is dropped. Everything else in FileFold
  works without Tritomite.

**Background tasks**
- Copies, transfers, compressing, extracting and deleting go on when you leave
  FileFold or close it. A notification shows how far they are, how fast, and
  how long is left, with a **Cancel** button; another tells you how they ended.
- **Run in background** (or back, or a tap outside the progress dialog) lets
  you go on using FileFold meanwhile. Each task shows under the top bar; tap
  one to bring its dialog back. Three run at once and further ones wait.
- Android allows this for up to six hours a day while the app is closed, then
  pauses the tasks until you open FileFold. If Android has shut the app down by
  then, start them again.

**Save from other apps**
- Share files, or text, from any app to **Save to FileFold**, then open a
  folder or network drive and tap **Paste**.

**Network drives**
- Shared folders on a NAS, a PC or a server, over **SMB** (Windows file
  sharing, SMB 2 and 3), **SFTP** (SSH), **FTP** and **FTPS** (FTP over TLS).
- Add one with **Add** under *Network drives* in the side panel or on the home
  page: the address, the shared folder (SMB), the user name and password, and
  optionally a domain, a start folder and a name. **Test connection** tries
  the settings before you save them. Leave the user name empty for a guest
  (SMB) or anonymous (FTP) login.
- On Android 17, the first time you open or test a drive FileFold asks for
  the **Nearby devices** permission. Android needs it before any app can
  reach a PC or NAS on your home network; servers on the internet work
  without it. If you refused it, a blocked drive says so and offers
  **Allow**.
- A drive works like any other folder: tabs, split view, sorting and a filter
  for the open folder. **Copy** and **Move** work both ways between the phone
  and a drive, and between drives; a move within one drive is a rename on the
  server, so nothing is sent over the network. Rename, new folder and delete
  work too. Drives have no trash, and the delete dialog says so.
- Tap a file to view it: it is downloaded (up to 64 MB) and shown in the same
  viewers as files on the phone.
- **Edit in place:** text files open in the editor, and **Save** sends them
  back to the drive, keeping their owner and permissions there. If the file was
  changed on the drive since you opened it, FileFold asks before overwriting.
- **SSH keys:** an SFTP drive can sign in with a key instead of a password.
  Choose the key file, paste it, or let FileFold create a new Ed25519 key and
  copy its public half for the server's `~/.ssh/authorized_keys`. OpenSSH, PEM
  and PuTTY keys work, with or without a passphrase.
- **Dropped connections:** when the network goes away in the middle of a
  transfer, FileFold connects again and carries on from where the file had got
  to. It gives up after ten minutes without progress.
- Passwords and SSH keys are encrypted with a key kept in the Android Keystore, which never
  leaves the phone.
- **Server identity:** the first time FileFold reaches an SFTP or FTPS server
  it remembers the server's host key or certificate. If a different one turns
  up later, FileFold stops before sending your password and shows the new
  fingerprint, so you can tell a reinstalled server from someone
  intercepting the connection.
- The connection stays open while you browse, and one that was dropped (the
  server restarted, the phone changed networks) is replaced by itself.
- Edit or remove a drive with the pencil next to it in the side panel, or
  **Edit drive…** in its menu.

**Browsing**
- List and grid views, with thumbnails for photos, videos, PDFs (the
  first page), music (the album cover), e-books (EPUB) and comics (CBZ).
- Breadcrumb path bar and pull to refresh.
- **Search** looks through the current folder and everything below it, and
  lists matches as it finds them. Type words in any order, or a pattern such
  as `IMG_*.jpg`. Chips narrow it to a kind of file (images, videos, audio,
  documents, code, archives, apps), to files changed in the last 7 days, or
  to files over 50 MB. A chip on its own works too: tap **Images** at the top
  of storage to see every picture. It also searches inside an open archive.
  **Inside files** looks for the words in the files as well: text, code, Word,
  Excel, PowerPoint, OpenDocument, EPUB and, on Android 15 and later, PDF. The
  line with the match is shown under the name.
- **Recent files** in the drawer lists what changed in the last week, newest
  first.
- **Favourites** sit near the top of the side panel. Pin the folder you are in
  with the **Add** button in that section (or **Add to favourites** in the
  folder's menu), or select one or more folders and choose **Add to
  favourites**. The × next to a favourite removes it.
  Hold FileFold's icon on the home screen to open the first four directly.
- **Add to home screen**, in a folder's menu or with a folder selected, gives
  that folder an icon of its own there.
- The **Favourites** widget lists your favourites with how many files came in
  or changed during the last day, and the latest one. A tap opens the folder.
- **Storage usage** (in the menu) adds up what each sub-folder holds, puts
  the biggest first with a bar for its share, and shows how full the volume
  is. It stays on as you move between folders. The drawer shows free space
  for each volume.
- Selected items get a floating toolbar at the bottom (copy, move, share,
  rename, delete), within reach of your thumb.
- Each folder remembers its scroll position when you come back to it, and
  folders you have already visited appear instantly.
- **Predictive back:** as you swipe back, the current folder shrinks and slides
  away and the parent folder shows behind it, so you can see where you are
  going. Let go early to stay put. Going into a folder slides the other way.
- Storage locations: internal storage, any SD card or USB drive, and the
  standard folders (Downloads, Documents, Pictures, Camera, Music, Movies).
- Colours follow your wallpaper (Material You), in light and dark theme.
- 27 file types each get their own icon and colour: images, design files,
  video, audio, PDF, documents, spreadsheets, presentations, e-books, text,
  source code, web files, data and config, subtitles, archives, disk images,
  Android apps, programs, fonts, databases, contacts, calendars, 3D models,
  torrents, and keys and certificates.

**Settings**
- A **search** through every setting, and live previews of the look and the motion.
- **Look:** light, dark or pure black; colours from your wallpaper (Android 12+),
  or eleven accents and any hue of your own; four palettes, three levels of
  contrast and four corner sizes.
- **Motion:** springs that bounce or glide, their speed, and **Reduce motion**.
- File icon colours: change the colour of any file type, and choose whether
  they blend toward your theme colour (Material colour harmonisation).
- Browsing, editor and auto-sort options.

**Sorting**
- Sort by name, date, size or type, ascending or descending, with folders
  first or mixed in.
- Names sort naturally, so `file2` comes before `file10`.
- Your choice is saved and applied automatically to every folder you open.
- **Auto-sort into folders** tidies a messy folder (Downloads, say). It moves
  loose files into `Images`, `Videos`, `Audio`, `Documents`, `Code`,
  `Archives`, `Apps` and `Other`, or into one folder per month. You see a
  preview first, nothing is ever overwritten, and one tap on **Undo** puts
  everything back.
- In Settings you can switch off any group (its files stay where they are),
  rename its folder, nest it (`Sorted/Images`), or send two groups to the same
  folder. Auto-sort can also tidy sub-folders into `Misc` or a folder you name.
  The folders it sorts into are never moved themselves.

**File operations**
- Copy, move, delete, rename, share, new folder and new text file.
- Long jobs show a progress dialog that you can cancel at any point. A
  cancelled copy or archive never leaves a half-written file behind.
- When something you paste is already there, FileFold asks: **Keep both** (the
  new one becomes `report (1).pdf`), **Replace** or **Skip**. A replaced file
  goes to the trash if that is on (drives have none), and only once the new one
  has arrived whole. Folders are never replaced. Files pasted out of an archive
  always keep both.

**Archives**
- Archives open like folders, so you can browse them without extracting.
  A banner shows the format, the file count, the total size, and how much
  space the compression saves.
- Text files and images inside an archive preview in place.
- Extract everything, extract a selection, or copy entries out of the
  archive and paste them into any folder.
- When an archive holds a single top-level item, extraction puts it straight
  next to the archive instead of wrapping it in a new folder.
- APK, JAR, DOCX, XLSX and EPUB files are ZIP files inside. Open one and tap
  **Browse contents** to look inside it.
- Password-protected ZIP, 7z and RAR archives ask for the password. ZIP files
  open with either kind of encryption, AES or the older ZipCrypto.
- New ZIP and 7z archives can have a password. The contents are encrypted with
  AES-256; the file names stay readable.
- Archives that try to write outside the destination folder ("zip slip"
  attacks) are blocked.

| Format | Browse and extract | Create |
|---|:---:|:---:|
| ZIP (including password-protected; also APK, JAR, DOCX, EPUB…) | ✓ | ✓ |
| 7z (including password-protected) | ✓ | ✓ |
| TAR, TAR.GZ / TGZ, TAR.BZ2, TAR.XZ | ✓ | ✓ |
| RAR 4 and RAR 5 (including password-protected) | ✓ | — |
| TAR.LZMA, TAR.Z, GZ, BZ2, XZ, LZMA, Z | ✓ | — |
| AR / DEB, CPIO, ARJ | ✓ | — |

Creating RAR files needs WinRAR's proprietary compressor, so no free app can
do it.

**Trash**
- Deleting moves items to the trash, and a snackbar offers **Undo**. The
  trash is in the drawer: restore items to where they were, delete them for
  good, or empty it. Items are removed automatically after 30 days.
- Moving to the trash is instant, because each storage volume has its own
  trash folder (`.FileFoldTrash`, hidden, and ignored by gallery apps).
- The delete dialog can skip the trash, and Settings can turn it off.

**Free up space**
- One page, from the storage card on the home page, for what could go: the trash, duplicates, app installers, files of
  50 MB or more, and downloads that have not changed for three months.
- Nothing is ticked for you. What you tick goes to the trash, with **Undo**. The private folders of apps are left out.

**Duplicates**
- **Find duplicates** in a folder's menu, or on the home page for all of internal storage, finds files with the same
  contents, whatever they are called.
- The copies are ticked for you, except for source code and other files that programs need, and those in the folders of
  other apps. One of each always stays.
- The ticked ones go to the trash, also if deleting usually goes around it, and **Undo** brings them back. A file that
  has changed since it was compared is left alone.

**Batch rename**
- Select several items and choose **Rename all**. The new name is a template:
  `{name}` is the old name, `{n}` a counter and `{date}` the day the file was
  last changed, so `Holiday {n}` gives `Holiday 01.jpg`, `Holiday 02.jpg`.
  Text can also be found and replaced in the old names. Extensions are kept,
  a preview shows the result, and the rename can be undone.

**Viewers**
- **PDF:** pages in a scrolling column with zoom, drawn by Android's own
  renderer.
- **Audio and video:** a built-in player with seek and 10-second skip. Formats
  Android cannot play offer **Open with** instead.
- **Pictures:** pinch and double-tap zoom, and arrows to step through the
  other pictures in the folder.
- **Bytes:** any file can be shown as a hex dump, however large.
- **Checksums:** CRC32, MD5, SHA-1 and SHA-256 of a file, with a box to paste
  an expected value and see whether it matches.
- **Details** include picture dimensions, audio and video length, resolution
  and tags, and for an APK the app's name, package, version and the Android
  version it needs, with an **Install** button.
- PDFs, audio and video inside an archive preview without extracting it.

**Keyboard shortcuts** (hardware keyboard): **Ctrl+A** select all, **Ctrl+C**
/ **X** / **V** copy, cut, paste, **Ctrl+F** search, **Ctrl+T** / **W** new
and close tab, **Ctrl+N** new folder, **Ctrl+H** hidden files, **Delete**,
**F2** rename, **F5** refresh.

**Text editor**
- Opens source code, config, log and other plain text files up to 5 MB, and
  stays quick with big files: only the paragraph you edit is re-measured and
  only the lines on screen are drawn. Files
  without an extension, such as `README` or `Makefile`, open too, as long as
  they hold text.
- Undo and redo, find and replace (match case, replace all), word wrap, line
  numbers, adjustable text size.
- A status bar shows the line, column, line count, encoding and line endings.
- Saving keeps the file's encoding (UTF-8, UTF-16 or Windows-1252), its byte
  order mark and its Windows (CRLF) line endings exactly as they were. Saves
  on the phone are atomic: the new text goes to a temporary file that then replaces the
  original, so a crash mid-save cannot leave a half-written file.
- With a hardware keyboard: **Ctrl+S** saves, **Ctrl+F** opens find, and
  **Ctrl+G** / **Ctrl+Shift+G** jump to the next or previous match.
- Asks before you leave a file with unsaved changes.

## Default file manager

Android has no single "default file manager" setting. Instead, each kind of
item opens in whichever app you chose for it, and FileFold registers for:

- **Folders** that other apps ask to show, and **View downloads** (from a
  download notification, for example). They open in FileFold as a new tab.
- **Files**: archives open to browse, and text, PDFs, pictures, audio and
  video open in FileFold's viewers. A file that only exists inside another
  app (an email attachment, say) is copied and opened read-only.
- **Choosing files**: when an app asks you to pick a file to attach or upload,
  FileFold is offered. It shows only the kinds of file the app accepts, and
  lets you pick several when the app allows it.

**Settings › Default file manager** shows which app opens each kind of item
now. **Set** asks Android to choose: pick FileFold and tap **Always**. If
another app was chosen with "Always" before, **Change** opens its app info,
where *Open by default › Clear defaults* undoes that.

## Foldable support

The layout follows the size and shape of the window, not the device model.

| State | Layout |
|---|---|
| Folded, or a normal phone | One pane at a time. Storage locations open from the menu button. |
| Unfolded (600 dp wide and up) | The file list and the open file side by side, with a divider you can drag to resize them. |
| Unfolded and wide (840 dp and up) | As above, with a navigation rail for storage locations. |
| Book posture (half open, hinge vertical) | The two panes sit on either side of the hinge, never across it. |
| Tabletop posture (half open, hinge horizontal) | The editor and image viewer put the content on the upright half and every control on the flat half, like a small laptop. A settings page splits at the hinge, with its preview on the upright half. |

Folding or unfolding mid-task keeps everything: the current folder, scroll
position, selection, clipboard, and any unsaved text in the editor. The
activity is never restarted for a size change.

## Building

You need JDK 17 or newer and the Android SDK, with platform 37.2 (Android 17
QPR2) installed. Compose 1.13 compiles against it; the app still runs on
Android 11 and newer.

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit and screen tests; -Proborazzi.test.record=true saves pictures in app/src/test/screenshots
./gradlew installDebug           # build and install on a connected device
```

The SFTP, FTP and FTPS tests start real servers inside the test run. SMB has
no server that runs in Java, so its tests run only against a real share named
by an environment variable, and are skipped otherwise:

```sh
FILEFOLD_SMB_TEST=192.168.1.20:445:share:user:password ./gradlew testDebugUnitTest
```

They work in a folder of their own and remove it afterwards.

Every push to GitHub runs the tests and builds the optimised release APK. It is
attached to the run as the **FileFold-apk** artifact, so you can install it
without building anything. Install the release build rather than a debug one:
debug builds of Compose apps are much slower, and scrolling stutters.

These test builds are signed with a development key kept in the repository
(`app/signing/dev.keystore`), so each new build installs over the last one and
keeps your settings. That key is not a secret. The [latest release](../../releases/latest)
is signed with a private one, so uninstall a test build before you install a release.

### Releasing

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and write what is new to
`fastlane/metadata/android/en-US/changelogs/(versionCode).txt`. Once that is merged into `main`, the workflow Release
tests, builds, signs and publishes it. Changes that leave the version alone release nothing. The secret `RELEASE_KEY`
holds the signing key in Base64. Without it, or with another key than the latest release has, nothing is published.

On first launch FileFold asks for **All files access**. Android requires this
permission for an app to manage files outside its own folder. Network drives
on your home network also need **Nearby devices** on Android 17, which
FileFold asks for when you first open one. **Notifications** are asked for
during the first long task, and are only used to show progress and results;
tasks run without them too.

## How the code is laid out

```
app/src/main/java/io/github/l0gic0l/filefold/
├── core/       File operations, sorting, search, trash, batch rename, checksums, auto-sort,
│               text encoding. Plain Kotlin, unit tested.
├── archive/    Archive formats, reading/writing/extracting, and the in-archive folder tree.
├── data/       Saved settings (DataStore) and the Keystore encryption for drive passwords.
├── remote/     Network drives: SMB (smbj), SFTP (JSch) and FTP/FTPS (Commons Net) behind one
│               interface, plus copying between the phone and a drive.
├── tasks/      Long jobs that outlive the screen: the task list, the foreground service that keeps
│               the app running, and its notifications.
├── util/       Formatting, storage volumes, handing files to other apps.
└── ui/
    ├── FileFoldApp.kt   Adaptive layout: panes, drawer or rail, hinge handling.
    ├── browser/         Home page, folder panes and split view, dialogs, and the ViewModel
    │                    holding all browsing state.
    ├── detail/          Text editor, image, PDF, media and hex viewers, file details.
    ├── picker/          Choosing files for other apps.
    ├── settings/        The settings, their search and previews.
    ├── components/      File icons, the tabletop posture layout, search bar and page frames.
    ├── adaptive/        The split of a settings page at a foldable's hinge.
    ├── expressive/      Material 3 Expressive parts: shapes, connected buttons, stacks.
    ├── motion/          Animation speed and Reduce motion.
    └── theme/           Wallpaper or built-in colours, palettes, contrast, corners, file colours.
```

Everything that touches the disk lives in `core/` and `archive/`, which have
no Android dependencies, so the tests run in seconds on any computer. The
archive work uses Apache Commons Compress, XZ for Java, junrar, and Zip4j for ZIP files with a password.

## Known limitations

- Files over 5 MB are too large for the editor. They open in another app instead.
- Archives are read-only: you can create new ones, but not add files to an
  existing archive.
- The player handles what Android can decode (MP4, MKV, WebM, MP3, FLAC, OGG,
  WAV and similar). Other formats open in another app.
- Password-protected PDFs open in another app.
- A search stops at 2,000 matches and asks you to narrow it down.
- A search inside files reads the first 5 MB of text and the first 300 pages of a
  PDF. It does not read scans, the old .doc, .xls and .ppt formats, or numbers in
  spreadsheet cells.
- Only text files can be edited on a network drive. If the connection drops
  during a save, the file there may be incomplete until you save again; your
  edits stay in the editor.
- On a network drive, search filters the open folder rather than searching every folder
  below it, which would take too long over the network, and pictures show
  icons rather than thumbnails.
- SMB 1 is not supported, only SMB 2 and 3. Very old NAS boxes that offer
  only SMB 1 can usually be switched to SMB 2 in their settings.
- SMB signs in with a user name and password, not Kerberos.

## Licence

MIT. See [LICENSE](LICENSE).

## Roadmap

What comes next is in [ROADMAP.md](ROADMAP.md).
