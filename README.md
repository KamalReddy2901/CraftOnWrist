# Craft on Wrist

A standalone Wear OS companion for the Craft document **Things to do**. The round watch app displays task counts, sections in Craft order, task details, and upcoming scheduled tasks. Tiles and watch-face complications read the cached snapshot on the watch. The app needs internet access for a fresh sync.

**Features**

- Task counts, sections in Craft order, task details, and an Upcoming view with overdue tasks on top
- Complete, reopen and drag to reorder tasks from the watch (writes back to Craft)
- Three tiles (Priority, Deadlines, Overview) and three complications (Pending, Priority Count, Next Deadline)
- Hourly background sync with offline cache, plus deadline reminders and an optional morning briefing
- Nothing OS 5.0 look: true black, Doto hero numbers, a 48-dot Glyph ring that fills as you finish tasks
- Demo mode with sample tasks, so you can try it before connecting Craft

![Screens at 227 dp and 192 dp, plus tiles (demo data)](docs/screenshots/overview.png)

**Tech stack:** Kotlin, Jetpack Compose for Wear OS (Material 3 1.7.2), Wear Tiles and complications, WorkManager, Android Keystore for the API key, Robolectric + Roborazzi screenshot tests. AGP 9.2, compileSdk 37, package `com.craftonwrist`.

## Build on macOS

Use JDK 21 and Android SDK Command-line Tools. Install the SDK platform, build tools, and ADB, then run the Gradle wrapper.

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-37.0" "build-tools;36.0.0" "platform-tools"
./gradlew assembleDebug testDebugUnitTest lintDebug
```

On the Mac where this project was built, the JDK is at `$HOME/.local/share/craft-on-wrist/jdk-21.0.13.1+2/Contents/Home`. Set `JAVA_HOME` to that directory if your shell otherwise uses the system JDK. The signed debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

The JVM tests cover the Craft response shapes, section ordering and renames, task removal and completion, links, date-only scheduling, and reminder deduplication.

## Install on a Galaxy Watch 7

1. Connect the Mac and watch to the same Wi-Fi network.
2. On the watch, go to **Settings → About watch → Software information**. Tap **Software version** repeatedly until Developer options are enabled.
3. Under **Settings → Developer options**, enable **ADB debugging** and **Wireless debugging**. Open **Pair new device** and keep the pairing screen visible.
4. In Terminal, pair with the address and port on the pairing screen. Enter the six-digit code at the terminal prompt.
5. Return to the main **Wireless debugging** screen. Use the address and port shown there to connect, then install the APK.

```sh
export PATH="$HOME/Library/Android/sdk/platform-tools:$PATH"
adb pair WATCH_IP:PAIRING_PORT
adb connect WATCH_IP:DEBUG_PORT
adb devices -l
adb -s WATCH_IP:DEBUG_PORT install -r app/build/outputs/apk/debug/app-debug.apk
adb -s WATCH_IP:DEBUG_PORT shell am start -n com.craftonwrist/.MainActivity
```

You can open **Preview demo** on the watch before connecting Craft. The demo uses sample tasks inside the app, and you can check off and reorder them to try the controls. Nothing is sent to Craft.

[Android's Wear OS Wi-Fi debugging guide](https://developer.android.com/training/wearables/get-started/debug-wifi)

## Connect Craft

In Craft on the Mac, open **Connections** and create an **API Connection**. Choose **Selected Documents**, select only **Things to do**, select **API Key** for access, and use **Read and write** if you want to edit tasks from the watch. **Read only** works for viewing and syncing. Copy the generated API URL and key when prompted by the local setup script.

```sh
./scripts/configure-watch.py --serial WATCH_IP:DEBUG_PORT
```

Both prompts hide what you type or paste. The script sends the values to the watch through ADB, then opens the app. The watch imports them from its private app directory, removes the staging file, and encrypts the saved connection with Android Keystore. You can also use **Connect Craft** on the watch. **Settings → Change Craft connection** lets you update it later.

The app requests only document `58E0504A-95C6-45DF-BA17-9FE62202444B` through Craft's JSON `GET /blocks` endpoint. The share link identifies the document for a reader. The API connection URL is the value you enter in setup.

[Craft API setup](https://support.craft.do/en/integrate/api) · [Selected Documents API](https://connect.craft.do/api-docs/documents/)

## Edit tasks from the watch

Tap the checkbox next to a task to complete it in Craft. Turn on **Completed tasks** in Settings to see completed items and reopen them.

Press and hold a top-level task row in a section until it lifts, then drag it up or down. Release at the highlighted insertion line to save the order in Craft. Upcoming is sorted by date.

Edits require a network connection and a Craft API connection with **Read and write** permission. The app refreshes from Craft after a save.

## Add tiles and complications

In the watch's tile picker, add **Craft Priority**, **Craft Deadlines**, or **Craft Overview**. Tap a tile to open its corresponding app screen. The overview shows the first five sections, with additional sections available in the app.

In a compatible watch face's customization menu, choose a complication slot and look for **Craft Pending**, **Craft Priority Count**, or **Craft Next Deadline**. Counts use short text, and Next Deadline offers short and long text. Slot support depends on the watch face.

## Sync and reminders

Opening the app checks for updates, with a two-minute grace interval between automatic checks. **Refresh** bypasses this interval. WorkManager requests background sync about hourly when a network is available. Tiles and complications use the last cached snapshot. When Craft is unreachable, the app shows the cached data and the time of the last successful sync. A failed foreground sync queues a network-constrained retry with exponential backoff.

In **Settings**, allow notifications and enable the reminders you want. Day-before and same-day reminders are enabled by default. The morning briefing and unfinished-priority reminders are optional. The selected time applies to all four reminder types and defaults to 08:00 India Standard Time. Deadline alerts open the associated task. The morning briefing leads with due-today and due-tomorrow counts. Alerts can be snoozed for 30 minutes. WorkManager schedules a daily check for the selected time and also checks after fresh data is retrieved. Wear OS battery management can delay sync, reminders, snoozes, and surface updates. Use **Test notification** in Settings to check delivery.

Dates come from Craft's date-only `scheduleDate` fields and are interpreted as calendar dates in Asia/Kolkata. The Upcoming view starts with today's pending tasks. Completed and cancelled items are excluded from counts, deadlines, and reminders. Enable **Completed tasks** to see them in task lists.

## Design

The interface follows Nothing OS 5.0, using the same tokens as StructuredOnWrist:

- Pure black background, `#1B1B1B` surfaces, and white text at 100, 50 and 18 % opacity. No shadows, gradients or blur.
- "On" and "done" invert to white with black content: switches, checkmarks and the primary button. Nothing is coloured to look active.
- Red (`#D71921`) appears at most twice on a screen, and only for overdue tasks.
- Geist for text and Geist Mono for numbers and dates. Doto, a dot-matrix face, is used for the one hero number on a screen. Only small labels are uppercase. All fonts are bundled under the SIL Open Font License; see `licenses/`.
- A Glyph-style ring of 48 dots runs round the bezel and fills as tasks are completed. It flashes fully lit when you complete a task, with a confirm haptic. A single breathing dot shows syncing.
- Motion uses 100, 200 and 300 ms with one decelerating curve. Haptics fire only on completing a task, toggling a switch, a failed save, and picking up or dropping a task.
- Each screen's main action sits in the Wear OS edge button. Side margins scale with the screen, and screenshots are checked at 192 dp and 227 dp.

Tokens and shared components live in `Design.kt`, and tiles use the same palette and dot ring.

Overdue tasks appear at the top of **Upcoming** and on the Deadlines tile.

## Screenshots

`ScreensTest` and `SmallScreensTest` drive the demo with Robolectric and render each screen at Galaxy Watch size and at 192 dp. Record PNGs to `app/build/screens/` with:

```sh
./gradlew testDebugUnitTest --tests '*ScreensTest*' -Droborazzi.test.record=true
```

## Troubleshooting

- **ADB pairing or connection fails.** Verify the Mac and watch are on the same Wi-Fi network. The pairing and debugging screens normally show different ports. Toggle Wireless debugging and use the new debug port if it changes.
- **ADB lists more than one device.** Pass `-s WATCH_IP:DEBUG_PORT` to ADB and `--serial WATCH_IP:DEBUG_PORT` to the setup script.
- **Craft denied access.** Check that the connection is enabled and that its URL and key came from the same API connection. A missing-document response can also mean **Things to do** was excluded from the connection.
- **No reminders.** Check notification permission for Craft on Wrist, the reminder toggles, and the configured IST time. Open the app and refresh to make sure the latest task dates are cached.
- **A task link won't open.** A browser or app that handles the link must be installed on the watch. Web links are copied to the watch clipboard when there is no handler. Internal Craft block links open the document share page.
