# Notes for Claude

Android TV app for https://chetv.ru: its own lists of shows and episodes, and the site's player in a WebView with
native controls. The site's pages are still there: "Старая версия" in the settings, and if the player fails. `README.md`
explains what it does, how to build it and how it is released, `MAINTENANCE.md` how to connect to a TV,
test on it, choose version numbers and find problems. Everything seen in the app is Russian, or German if
chosen on the start screen: every text belongs into `values/strings.xml` and `values-de/strings.xml`.
Private notes (people, the TV, decisions) are in `CLAUDE.local.md`, which is not in the repository.

## Rules

- **A push to `main` publishes a new version**, which the TVs offer at once. Try changes on another
  branch first (there only the tests run) and, if possible, on a TV.
- This repository is public: no personal details, no addresses of devices, no signing key
  (`che-tv.jks`), no password (`keystore.properties`). Git ignores these files; leave it that way.
- Never uninstall the app from a TV or clear its data: that deletes the list of watched videos and the
  permission for updates. Always install with `install -r`.
- Someone may be watching. Look at the screen before installing or pressing keys:
  `adb -s DEVICE exec-out screencap -p > screen.png`.
- Always the best picture quality, even if a video then takes longer to start (`quality.js`).
- Every bug gets a test that fails without the fix.

## Tests

    ./gradlew testDebugUnitTest      # app: keys, history, updates, start test, pictures, leaving
    tests/pages/run.sh               # scripts in the page, needs Playwright (see the file)

Both use copies of the site's structure. chetv.ru itself is only reachable from a home connection,
so the real site can only be checked on a TV, in the browser or in the emulator on the Mac
(`MAINTENANCE.md`, "Without a TV"). In the cloud the emulator's WebView crashed with every page.

## Good to know

- `am force-stop tv.family.che` before the start test, and to make the app ask for updates at once.
- adb can only send a tap or a long press with one repeat. Holding a key for some seconds has to be
  tried with a real remote, or with the virtual one in the emulator.
- The site remembers the position in an episode by itself; on its pages the app only jumps if the site starts at 0. On
  the app's own page (`player.html`) and in the channel's programme (`Stream`) the app decides.
- The site's server checks which page the player is in. Let the player ask by itself, and never imitate its requests.
- Videos blocked outside Russia are marked and left out. No ways around the block.
