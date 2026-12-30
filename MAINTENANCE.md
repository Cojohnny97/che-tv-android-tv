# Maintaining the app

How to set up a computer, connect to the TV, test, release and find problems. What the app does and why
is in [README.md](README.md).

In all commands `DEVICE` stands for the TV's name in `adb devices`.

## In short

1. Create a branch, change something, add a test.
2. Run the tests (below) and push the branch. GitHub runs them again; nothing is released.
3. Try it on a TV.
4. Move the change to `main`. GitHub releases it, and the TVs offer the update.

    ```
    git checkout main && git merge --ff-only my-branch && git push
    ```

## Set up a computer

| What | How |
|---|---|
| Java 21 | `brew install --cask temurin@21`, then `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` |
| Android SDK | comes with Android Studio; `export ANDROID_HOME=~/Library/Android/sdk`. Needs platform 35 and build-tools |
| adb | is part of the SDK: `export PATH=$PATH:$ANDROID_HOME/platform-tools` |
| Node | only for the page tests, once: `npm install --no-save --no-package-lock playwright@1.66.1 && npx playwright install chromium` |

To build an app that installs over the one on the TV, two files are needed in this folder. Neither is in
the repository, and Git ignores both:

- `che-tv.jks`, the signing key
- `keystore.properties` with the line `password=…`

**Keep a copy of both in a safe place.** Without the key no update can ever be installed again: the app
would have to be uninstalled, which deletes the list of watched videos. GitHub has the key too, but its
secrets cannot be read back.

## Connect to the TV

Once, on the TV (the names differ a little from TV to TV):

1. Settings, System, About: press OK seven times on "Android TV OS build". This unlocks the developer options.
2. Settings, System, Developer options: switch on "Wireless debugging" and open it.
3. Choose "Pair device with pairing code". On the computer, in the same network, with the address and the
   code that the TV shows:

        adb pair ADDRESS:PAIRING-PORT

Then, and again whenever the connection is gone:

    adb mdns services                # lists TVs with their current address and port
    adb connect ADDRESS:PORT         # the port on the "Wireless debugging" page, not the pairing port
    adb devices

The port changes, for example when the TV restarts. The same TV can be listed twice, with its address and
with a long name; that is why every command needs `-s DEVICE`.

## Before touching a TV

Someone may be watching. Look first, every time:

    adb -s DEVICE exec-out screencap -p > screen.png
    adb -s DEVICE shell dumpsys window | grep mCurrentFocus     # which app is in front

- Install only with `install -r`. **Never uninstall the app or clear its data:** that deletes the list of
  watched videos and the permission for updates.
- A test that plays a video changes its position and its place in the list.

## Install a build by hand

    ./gradlew assembleRelease -Pnumber=NUMBER
    adb -s DEVICE install -r app/build/outputs/apk/release/app-release.apk

The number decides whether the TV will later take the real release:

- **Small change:** use the number that is on the TV, for 2.4.3 that is `-Pnumber=3`. Android accepts the
  same number again, and the next release is newer.
- **Bigger change:** raise the version on the branch (see "Version numbers"). A build without a number is
  then newer than the app on the TV and older than the release that follows.

Do not use the number of the *next* release: the app would take the test build for that release and not
offer it. Android refuses lower numbers than the installed one.

    adb -s DEVICE shell dumpsys package tv.family.che | grep -E 'versionName|versionCode'

Once per TV, so that the app may install its own updates:

    adb -s DEVICE shell appops set tv.family.che REQUEST_INSTALL_PACKAGES allow

## The beta

    ./gradlew assembleBeta
    adb -s DEVICE install -r app/build/outputs/apk/beta/app-beta.apk

It is an app of its own (`tv.family.che.beta`, with an orange strip in its picture) and does not touch the normal
one: it has its own list of watched videos, and neither offers updates nor gets any.

## Tests

    ./gradlew testDebugUnitTest      # the app, about 20 seconds
    tests/pages/run.sh               # the scripts in the page, in Chromium

One test class: `./gradlew testDebugUnitTest --tests '*HeroTest*'`. `HomeTest` also draws the start screen
to `app/build/test-pictures/`, and `PreviewsTest` the row of pictures; rounded corners are only visible on a
real TV. Taking a picture out of a real video (`FrameDecoder`) can only be tried on a TV.

| Test | Checks |
|---|---|
| `HomeTest` | moving through the start screen with the arrows, everything selected is fully visible |
| `HeroTest` | the large picture and its texts follow the selection |
| `OrderTest` | order of shows and episodes, names of the shows |
| `KeysTest` | the remote control in full screen, skipping, controls |
| `PreviewsTest` | the pictures while skipping: which ones, in which order, the video first |
| `WatchTest` | opening videos, full screen, what gets into the list |
| `AwayTest` | leaving the app while a video loads or plays |
| `BackTest` | Back: one step back, held: the start screen, from everywhere |
| `StreamTest` | the channel's programme: which video comes when and from where, what is left out |
| `ProgramTest` | the same on the screen: nothing of the site is seen in between, keys, breaks, failures |
| `GuideTest` | the schedule with its marks, and the two languages |
| `ShowsTest` | the app's own lists: order, all episodes, columns, special pages, what is blocked, memory |
| `DirectTest` | from these lists into the video and back, without the site being seen; the next episode; what if the player does not come |
| `WarmUpTest` | Android's WebView is started while nobody presses a key |
| `LateTest` | the site's pictures wait until the video runs |
| `UpdateTest` | finding and installing updates, the start test |
| `tests/pages/*.js` | the scripts in `app/src/main/assets`, on copies of the site's pages in `tests/pages/web` |

**Every bug gets a test that fails without the fix.** Try that: take the fix out once and see the test fail.
A test that also passes without the fix checks nothing.

The page tests depend a little on the speed of the computer, so `run.sh` repeats a failed one up to two times. To
see which test failed on GitHub, open the run under "Actions" while logged in.

The tests use copies of the site. chetv.ru answers automated requests with an error (403), so the real site
can only be checked on a TV, in the emulator (below) or in a normal browser.

### Without a TV

The Android emulator on a Mac shows the real site and plays its videos (tried with Android 16, `arm64-v8a`,
1920x1080, 320 dpi, `-gpu host`), if the Mac is at home. It is no TV: speed, picture quality and the keys of
a certain remote can only be judged on one. The first arrow only switches from touch to keys.

adb cannot hold a key. A virtual remote can; its keys take the same way as those of a real one:

    mkfifo /tmp/remote; (exec 3<>/tmp/remote; adb -s emulator-5554 shell uinput - <&3) &
    echo '{"id":1,"command":"register","name":"TV Remote","vid":1,"pid":1,"bus":"bluetooth","configuration":[{"type":"UI_SET_EVBIT","data":["EV_KEY"]},{"type":"UI_SET_KEYBIT","data":["KEY_BACK","KEY_SELECT","KEY_UP","KEY_DOWN","KEY_LEFT","KEY_RIGHT"]}]}' > /tmp/remote
    key() { echo "{\"id\":1,\"command\":\"inject\",\"events\":[\"EV_KEY\",\"KEY_$1\",$2,\"EV_SYN\",\"SYN_REPORT\",0]}" > /tmp/remote; }
    key BACK 1; sleep 1.5; key BACK 0       # hold Back; SELECT is OK

### On the TV

Worth trying after a bigger change:

1. Start screen: arrows in all directions, the large picture follows.
2. OK on a video: opens in full screen and continues where it was left.
3. OK pauses, the controls stay; OK continues, they disappear after four seconds.
4. Left and right skip 10 seconds; held, faster and faster; also while paused. The row of pictures appears,
   and the video goes on exactly at the picture and the time in the middle. Try it right after the start too.
5. Back: hides the controls, leaves full screen, then the page, then the start screen with the same video selected.
   Held for a second, on the site and in a video: the start screen at once, without sound.
6. "Все шоу": arrows in the list, open a show, start an episode. Shortly before its end: it is shown to its last
   second, and the next one follows with the right name.
   The same with "Старая версия" in the settings: arrows on the site, open a show, start an episode.
7. Home button while a video is still loading: no sound may start.
8. "Сегодня на Че": what is on now is selected. OK plays it, Back leads to the schedule. Leave it for some
   minutes: it comes back with what is on by then.

Keys can be sent from the computer, but only as single presses. Holding a key for some seconds needs the
real remote.

    adb -s DEVICE shell input keyevent KEYCODE_DPAD_RIGHT       # also _LEFT _UP _DOWN _CENTER, KEYCODE_BACK

### Measure

    # how long a video takes to start: see "Start test" in README.md
    # is the start screen smooth: reset, press some arrows, then read "Janky frames"
    adb -s DEVICE shell dumpsys gfxinfo tv.family.che reset
    adb -s DEVICE shell dumpsys gfxinfo tv.family.che | grep -E 'Total frames|Janky|percentile'
    adb -s DEVICE shell dumpsys meminfo tv.family.che | grep 'TOTAL PSS'

For comparison, version 2.3 on a "Smart TV Pro" (Android 14): 3 % janky frames, 60 to 90 MB, start screen
visible after 0.9 seconds.

## Release

Every push to `main` is a release, except if only `*.md` files changed. How it works, the text for the
question on the TV (`TV: …`) and the two secrets are described in [README.md](README.md#releasing-a-new-version).

The `TV:` line has to be in the last paragraph of the commit message, together with lines like
`Co-Authored-By:`. All such lines since the last version are shown.

After the push, check that the run under "Actions" is green and that the new version is under "Releases".
Then on a TV: the app asks at most every six hours. To make it ask at once, close and open it:

    adb -s DEVICE shell am force-stop tv.family.che

### Version numbers

`app/build.gradle` has `versionCode 500 + number` and `versionName "2.6.$number"`. The number is that of the
release run on GitHub and goes up by itself. Failed runs count too, so there can be gaps.

For a bigger step raise both, for example to `600 + number` and `"2.7.$number"`. The number does not start
again. `versionCode` must never become smaller, or Android refuses the update.

The start screen shows both beside the buttons, for example "Версия 2.6.11 (511)".

Do not rename `release.yml`: the numbers would start again at 1.

### A bad version was released

Installed apps cannot go back to a lower version. Undo the change and release that as a new one:

    git revert COMMIT && git push

Until that is out, delete the bad release on GitHub, so that no more TVs are offered it.

## Something does not work

First ask which version it is. The start screen shows it in small letters beside the buttons.

Then get the app's own report. It begins anew each time the site is opened, so fetch it right after the problem:

    adb -s DEVICE pull /sdcard/Android/data/tv.family.che/files/report.txt
    adb -s DEVICE logcat -d -b crash | tail -50

It contains the addresses of the videos. Do not publish it, and replace them before using parts as test data.

| Problem | Likely reason |
|---|---|
| TV is not in `adb devices` | the port has changed, see "Connect to the TV" |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | the build has a lower number than the installed app |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | signed with another key. Do not uninstall; find the right key |
| No question about an update | asked less than six hours ago; or GitHub was asked more than 60 times in an hour from the same internet connection; or "Позже" was chosen, then there is only the button; or the release failed; or a test build with the same or a higher version is installed |
| The TV leads to its settings when updating | the permission is missing, see "Install a build by hand" |
| Release run fails at "Get the signing key" | the two secrets are missing |
| Release run fails at "Check the signature" | the secret contains another key |
| "Сайт не открывается" with "SSL 3", or up to 2.4.6 a black page | the TV does not know the root of the site's certificate; the report has a line "bad certificate". Compare `openssl s_client -connect chetv.ru:443 -showcerts` with `res/xml/network.xml` and add the new root there |
| The arrows do nothing useful on the site | the site was rebuilt: `nav.js`. Hold OK to use the pointer meanwhile |
| No native controls in full screen | `player.js` no longer finds the video |
| The next episode starts before the end | `player.js` no longer finds the cross in the countdown; the report has a line "the next episode waits" if it did |
| The next episode does not come at all | in some episodes the site has not set where the last part begins. Three seconds after the end the app then opens the next one itself: the report has a line "the player does not go on" (`player.html`, `WatchActivity.openNext`) |
| Videos open on the site's page | the report has a line "no player" with the reason, then `PlayerPage.java` and `player.html`. Or "Старая версия" is chosen in the settings |
| A video starts at 0 and then jumps | `player.js`, the part with `startAt`; the report has a line "command seek" |
| Videos are missing from the list, or have wrong names | `episodes.js`, or the title bar in `player.js` |
| No pictures while skipping | the report has lines with "previews": how many, or why not. No such line: `previews.js` did not find the list. After an error ("yet") the app tries again |
| Only 720p | `quality.js`; the report has lines with "qualities" and "picture is" |
| Ads or banners appear | add the network to `AdBlocker.java` |
| "Не получилось загрузить программу" | no connection, or `chetv.ru/api/schedule?data[date]=2026-12-30` has changed: `Schedule.java` |
| The stream skips a lot, or "Не получилось включить эфир" | the report has lines with "PROGRAM", "skipped" and "is not shown here" |
| A programme is marked as blocked although it plays, or the other way round | corrects itself as soon as the stream comes to it; blocked ones are tried again after two weeks. The player's message is recognised in `player.js` |

### When the site has changed

The app depends on these parts of the site:

- A show has one page, `chetv.ru/show/…`. The player is a frame from `odysseus.ctc.ru/player/PROJECT/VIDEO`;
  these two numbers identify an episode in the list.
- The player is based on hls.js. It loads `master.m3u8` with four versions, 640x360 to 1920x1080.
- `master.m3u8` also names lists of single pictures (`#EXT-X-I-FRAME-STREAM-INF`), which are used while skipping.
- The player's title bar contains the show and the episode.
- The preview pictures of the episodes are on the page, under `uploads/video/preview_picture/`.
- Before the end of an episode the player counts down and starts the next one. The app presses the cross in
  this countdown (`CountdownProgress…closeBtn`), so that the episode is shown to its end.
- The player keeps its address when it goes on to the next episode. It announces it to the page with the message
  `new_track`; the number in it is also on the episode's card (`data-vm-id`).
- The player talks to the page around it with messages: `getPageLocation` (it waits up to 1.5 seconds for the answer),
  `inited` with the episodes before and after, `inited-player`, `new_track`, `ended`, `error` with the number 102 for a
  blocked video. `player.html` answers and passes on what the app has to know. With `startAt=SECONDS` in its address
  the player begins there.
- It asks for `/playlist/PROJECT/VIDEO`, then for `master.m3u8` (each request can end at another server), then for the
  pieces' list, then for pieces of six seconds (`ahead.js`).
- The schedule comes as JSON, one TV day at a time, from about 6:20 to 6:20 in Moscow. `time_end` is the end of
  the first episode, not of the block. The episodes' addresses are numbered.

- The app's own lists: all shows come as JSON from `/api/projects`. A show's page has a tab for each season with
  its first eight episodes; the season's number at "show more" leads to all of them, `/api/videos/NUMBER`. "Опасные
  связи (18+)" has a page of its own, with a button for each season instead (`Shows.java`). The answers are kept in
  `cache/lists`, but only if they could be read.

The report contains an outline of the page and of the player. Change the copy in `tests/pages/web` first, so
that a test fails, then the script.

## Where is what

| File | Task |
|---|---|
| `HomeActivity` | start screen |
| `GuideActivity` | the schedule |
| `ShowsActivity`, `ShowActivity`, `Shows` | all shows, a show's episodes, and how they are read from the site |
| `SiteListActivity` | shows what is known of a list at once and asks the site for what is new |
| `BrowseActivity`, `Hero` | what all these screens have in common: buttons, rows of videos, and the large picture |
| `Schedule`, `Stream`, `Availability` | the channel's programme: what is on, which video to play, what is blocked |
| `Language` | Russian or German |
| `WatchActivity` | the videos and the website, the remote control, full screen, the list |
| `PlayerPage`, `assets/player.html` | the app's own page with only the site's player |
| `WarmUp` | starts Android's WebView before it is needed |
| `PlayerBridge`, `WebPlayer` | connect the site's video with Android's player controls |
| `Previews`, `FrameDecoder` | load the pictures for skipping, take them out of the video |
| `Filmstrip` | shows them in a row while skipping |
| `CursorLayout` | the pointer |
| `History`, `Pictures`, `Download` | watched videos and their pictures |
| `Updater` | updates from GitHub |
| `AdBlocker`, `LatePictures` | leave requests out, or answer them later |
| `res/xml/network.xml` | certificate roots that older TVs do not have |
| `Report`, `StartTest` | finding problems, measuring |

In `app/src/main/assets`, added to every page before the site's own scripts:

| File | Task |
|---|---|
| `player.js` | reports what the video does, carries out commands, full screen |
| `nav.js` | arrows jump from object to object |
| `episodes.js` | which episode is playing, opening a certain one |
| `quality.js` | best picture quality |
| `ahead.js` | loads the lists of a video before the player asks for them |
| `previews.js` | finds the list of pictures for skipping |
| `pictures.js` | loads the pictures that were kept back |
| `layout.js` | lays the page out as on a notebook |

The way of a key press in full screen: `WatchActivity.playerKey` → the Android controls → `WebPlayer` →
`PlayerBridge.send` → `player.js` → the site's `<video>`. The state comes back about once per second.

### Easy to get wrong

- The player is in a frame of another site. The page cannot look into it, so the scripts run in every frame
  and report to the app separately.
- Browsers only allow full screen after a real press. The app therefore really presses the player.
- The site remembers the position in an episode itself. On the site's pages the app only jumps if the site starts at 0.
  On its own page it tells the player where to begin, and in the channel's programme that place counts, whatever the
  player remembers.
- A press on a video that is running pauses it. While it is still loading, only one press may lead to full screen
  (`early` in `player.js`).
- Removing the selected view makes Android select another one for a moment, which looks like a choice.
- While the player controls fade out, Android selects the settings button, because it disappears last.
- Every screen needs `Language.wrap`, otherwise it appears in the TV's language. A new text belongs into
  `values` and `values-de`.
- The TV has little memory. Large pictures are released when a video opens.

## Keep up to date

- Libraries: `app/build.gradle` (media3, webkit) and `build.gradle` (Android plugin). Gradle itself:
  `./gradlew wrapper --gradle-version …`. After an update run all tests and try the list "On the TV".
- The actions in `.github/workflows` are fixed to a commit; the comment behind it names the version.
- `compileSdk` and `targetSdk` are 35. Raising `targetSdk` can change how Android behaves. The app is not in
  the Play Store, so nothing forces that step.
