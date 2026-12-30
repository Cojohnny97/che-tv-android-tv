# Че ТВ – chetv.ru on Android TV

A small private Android TV app. It shows what is on https://chetv.ru in lists of its own that are made for the
TV remote, and plays the videos with the site's player. No notebook, no HDMI cable, no casting: the TV streams
directly.

This is an unofficial app for family use. It is not connected with the website or its owners.
The newest version is under [Releases](../../releases). How to work on the app, connect to a TV, test and
find problems: [MAINTENANCE.md](MAINTENANCE.md).

- **Start screen:** open the shows, or continue one of the last 60 watched videos. Each show has a
  row with its episodes, the one watched last on the left. The selected video is shown large above
  the rows; when the app opens, that is the one watched last. A video opens in full screen where it
  was left. Only what was watched in full screen is in the list. Hold OK on a video to remove it, or to see all
  episodes. The list is stored only on the TV. The app's version is shown in small letters beside the buttons.
- **All shows** ("Все шоу"): shows, series and films, and the episodes of each season, all in the site's order,
  see [below](#shows-and-videos).
- **Today on Че** ("Сегодня на Че"): what the channel broadcasts today and tomorrow, at the TV's own time,
  and its programme as one stream, see [below](#the-channels-programme).
- **Language:** the button at the top right of the start screen switches the app's own texts between Russian
  and German. Russian is the default, whatever the TV is set to. Names of shows and the site stay Russian.
- **Settings:** the button beside it leads back to the old version, up to 2.5: "Все шоу" and the videos then open
  the site's pages, as described under "Website". Nothing is lost by changing, in both directions.
- **Website:** the button "Сайт" in the lists opens the site itself. There the arrows jump from object to object
  (videos, buttons, menu). On a page with a video, the video is selected first, and again when another episode is
  started. Hold OK to switch to a pointer that is moved with the arrows, and back. The app remembers the choice.
- **Full screen video:** the standard Android player controls, connected to the site's video. While
  skipping, a row of small pictures shows where the video will go on: exactly at the large one in the
  middle. The video jumps as soon as the skipping stops.

Videos shorter than 90 seconds (ads, teasers) and live streams are not put in the list.
The pictures are the site's own previews (`Pictures.java`). Which episode is playing is found out in
`episodes.js`: all episodes of a show share one page, so the app also remembers the player's number.

## The channel's programme

The live channel itself is blocked outside Russia. The schedule of the site is not, and most of what is on is
also there as a video. So the app puts the programme together itself (`Schedule.java`, `Stream.java`):

- Whoever joins gets what is on now, at about the same place. After that one programme follows the other. As
  the videos have no advertising in between, the stream gets ahead of the TV. Coming back leads to what is on
  now again.
- Long blocks: the schedule only names the first episode, the following ones come after it.
- If the site does not have the episode, another one of the same show is played.
- Some shows may not be watched outside Russia, for example "Солдаты"; films are mostly not on the site. In the
  schedule these are dark and marked "Недоступно" or "Нет на сайте". The stream leaves them out and says so. If
  something like this is on now, it continues where it was left, or with what comes next.
- What is blocked, only the player says, when it is asked to play. The app remembers it for the season
  (`Availability.java`) and tries again after two weeks. It does not try to get around it.

OK on a programme plays it, also an earlier or later one, holding OK opens the show's page. What is watched here
does not appear on the start screen; the last programme can be continued from the schedule.

## Shows and videos

- **A show** has a row for each season with its episodes, also in the site's order (`ShowActivity`). The episode
  watched last is selected, and how far each one was watched is visible.
- **A video** starts at once, in full screen, in the best quality and where it was left. Until it runs, its picture
  is shown. Back leads to the list it was chosen in, and "Все выпуски" to the show's episodes.
- **The next episode** follows by itself, after this one has been shown to its very end. After the newest one the
  app goes back to the list.
- What is blocked outside Russia is marked as in the schedule.

The lists are kept on the TV and are there at once. If one is older than half an hour, the site is asked while the
old one can already be used, and what is new appears by itself. Without a connection the old one stays. While
nothing is known yet, grey places show where the pictures will be.

For a video the app opens a page of its own with nothing but the site's player (`PlayerPage.java`, `player.html`).
If the player cannot be loaded, or the video does not start within 45 seconds, the site's page is opened instead.

"Че ТВ Beta" is a second app with the same functions, to try something out beside the normal one.

## Ads

- Banners from known ad networks are left out (list in `AdBlocker.java`).
- Links that open a new window are ignored unless they lead to the site itself.
- Ads inside the player still run. The site's own buttons stay visible during them. As soon as
  the site offers to skip the ad, a hint appears and OK presses the site's skip button.

## Remote control

| Button | On the site | While a video is full screen |
|---|---|---|
| Arrows | select the next object, or move the pointer | show the controls; left/right: 10 seconds back/forward, held: faster and faster, also while paused. With pictures it goes from picture to picture, so the first press can be 5 to 15 seconds |
| OK | click; on the video: full screen, also while it is still loading; on an episode: opens it in full screen; held: switch between objects and pointer | pause / continue, or press the selected control |
| Back | previous page, then the start screen | hide the controls, then leave full screen; in the channel's programme: the schedule |
| Back, held for about a second | the start screen at once | the start screen at once; the video continues there later |
| Channel up/down | scroll half a page | in the channel's programme: the next one / the one before |
| Menu | – | switch to the site's own player |

The button "Плеер сайта" (top right, visible with the controls) shows the site's own player
with the pointer, for example to choose the quality. Back returns to the native controls.

Holding Back leads to the start screen from everywhere, also from the lists.

Whoever goes back page by page on the site is told once per visit that Back can be held, until it has been used once.

## Install on the TV

    adb devices
    adb -s DEVICE-FROM-THE-LIST install -r che-tv-VERSION.apk

Or put the APK on a USB stick and open it with a file manager on the TV.

## Updates without a computer

When the start screen opens (at most every six hours), the app asks this repository for its latest
release. If that has a higher version number, a question appears; "Обновить" downloads and installs
it, "Позже" leaves a button on the start screen. Android only accepts the file if it is signed with
the same key, so nobody else can publish an update for this app.

**Once per TV:** allow the app to install its updates, so that Android does not send people to the
settings. This stays in place after updates, but has to be repeated if the app is uninstalled.

    adb -s DEVICE-FROM-THE-LIST shell appops set tv.family.che REQUEST_INSTALL_PACKAGES allow

## Releasing a new version

**Every push to `main` is a release.** GitHub runs all tests, builds and signs the app and publishes
it (`.github/workflows/release.yml`); the version number goes up by itself. If a test fails, nothing is
published. Changes only in `*.md` files do not make a new version. On other branches only the tests run.

A text for the question on the TV can be put at the end of a commit message, after an empty line. It is
optional, and without it only the question itself is shown:

    TV: Исправлены ошибки
    TV-de: Fehler behoben

The second line is for whoever has chosen German; there the Russian one is not shown. Versions up to 2.5.9
show both.

**Once per repository:** the signing key is not in here. Under Settings, Secrets and variables, Actions
there have to be two secrets:

| Name | Value |
|---|---|
| `KEYSTORE_BASE64` | the key file as text: `base64 -i che-tv.jks \| pbcopy` copies it on a Mac |
| `KEYSTORE_PASSWORD` | its password |

## Start test

Measures how long the video watched last takes to start in two ways: on the site's page, as up to version 2.5, and
with only the player. Each is measured eight times without sound; it takes about five minutes. The list of watched
videos is not changed. It can only be opened with adb:

    adb -s DEVICE-FROM-THE-LIST shell am force-stop tv.family.che
    adb -s DEVICE-FROM-THE-LIST shell am start -n tv.family.che/.StartTest
    adb -s DEVICE-FROM-THE-LIST pull /sdcard/Android/data/tv.family.che/files/start-test.txt ~/Downloads/

## Fast start

On an old TV with a poor connection a video now runs after 6 seconds instead of 20 (start test, middle of eight
starts each); at a time when the connection was worse, after 11 instead of 22. The reasons:

- **Only the player** (`player.html`): the site's page asks for more than a hundred other files first.
- **Android's WebView is ready** before a video is chosen (`WarmUp.java`): it is started while nobody presses a key.
- **The lists of a video early** (`ahead.js`): the player asks for them one after the other, and only when it is done
  with other things. They are loaded as soon as it is known where they are.
- **The right piece at once** (`player.js`): the player loads the beginning first and then goes to the place where the
  video was left. The app sets that place before anything is loaded. It is always the beginning of a piece of six
  seconds, so that the TV does not have to work through the pictures before it. A video therefore continues up to six
  seconds before the place where it was left.
- **Full screen while the video is loading**, behind its picture.
- Visitor counters are left out (`TRACKERS` in `AdBlocker.java`).
- On the site's pages the video comes first, the pictures follow as soon as it runs, after 12 seconds, or at the
  first key press (`LatePictures.java`, `pictures.js`).

The picture quality has no part in this: it is always the best one the connection can carry.

## Picture quality

The site offers versions up to 1920x1080. Its player normally takes no more than fits its size on
the page, which gives 720p. With `quality.js` it takes the best version the internet connection is
fast enough for. The report lists the versions and the size being shown.

## Pictures while skipping

The site's video comes with a list of single pictures, one every two seconds. The app loads one for every
ten seconds of an episode (`Previews.java`), about 4 MB in all. That takes one to two minutes, beginning with
the ones near the current position. The video comes first: pictures are only loaded while it has at least
15 seconds in reserve, while it is paused, or when someone skips. After an error the app tries again. They are
kept in memory only. Without them, skipping works as
usual, only with the time bar.

## If something does not work

The app keeps a report of the last visit, with the time in UTC: page and request addresses without their parameters,
and how the page around the video is built. No cookies, no typed text. Copy it to the computer:

    adb -s DEVICE-FROM-THE-LIST pull /sdcard/Android/data/tv.family.che/files/report.txt ~/Downloads/

## Build

Open the folder in Android Studio, or run `./gradlew assembleRelease`.
The APK is written to `app/build/outputs/apk/release/`.

- Tests: `./gradlew testDebugUnitTest` for the app, `tests/pages/run.sh` for the scripts in the page
- Start page: `START_URL` in `app/build.gradle`
- Signing: put the key `che-tv.jks` into this folder, and next to it `keystore.properties` with the line
  `password=…`. Git ignores both. Without them the app can be tested, but not installed as an update.
  Keep the key: updates only install over the old app if they are signed with the same one.
- Builds on a computer have the version 2.6.0, older than every release of 2.6 from GitHub.

The page tests contain copies of hls.js and Video.js (Apache License 2.0) and Swiper (MIT License).
