<p align="center">
  <img src="docs/images/logo.svg" width="128" alt="">
</p>

<h1 align="center">TV Spotlight</h1>

<p align="center">Voice-first search for Android TV: apps, films and TV in one place.</p>

A search popup for Android TV, a bit like Spotlight on a Mac. It works alongside your
launcher (such as Projectivy) instead of replacing it.

![Search results for Dune, showing which apps have each film](docs/images/screenshots/results-title.png)

- Opens as a see-through search bar over whatever is on screen.
- Listens straight away; the keyboard is there as a backup.
- Finds installed apps, and films and TV from TMDB with where each is streaming.
- Shows which of your installed apps has each title, and opens it there. When a title is
  on several, it asks which to use.
- Keeps itself up to date from this repository's releases, using
  [android-app-auto-update](https://github.com/adam-stott-dev/android-app-auto-update).

## Screenshots

| | |
| --- | --- |
| ![The search bar listening for a voice search](docs/images/screenshots/listening.png) | ![Choosing between Nuvio and Netflix for Dune: Part Two](docs/images/screenshots/pick-app.png) |
| Listens as soon as it opens | Asks which app when a title is on several |
| ![BBC iPlayer found as an installed app](docs/images/screenshots/results-apps.png) | ![The list of streaming apps in settings](docs/images/screenshots/streaming-apps.png) |
| Finds installed apps | Choose your streaming apps and their order |

## Setting up

1. Install the APK from the [latest release](../../releases/latest).
2. Open TV Spotlight, choose the settings button, and add a TMDB API key or read access token
   (themoviedb.org, then Settings, then API). Without one, only apps are searched.
3. To allow updates to install, on TVs without a settings screen for it:

   ```
   adb shell appops set io.github.adamstottdev.tvspotlight REQUEST_INSTALL_PACKAGES allow
   ```

## Opening a title

Exact-title links need each service's own id, which TMDB doesn't provide. For now a title opens
the app's search for it where the app supports that (Netflix and YouTube links, or Android's
standard search intent), and otherwise the app's home screen.

## Releases

Every merge to `main` builds a signed APK and publishes it as a GitHub release, numbered
`0.1.<run number>`. The workflow needs these
repository secrets, the same key every time:
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
`TMDB_KEY` is optional and builds a TMDB key into the APK, where anyone with the file can read it.

Pull requests run the same tests and build, and keep the APK as a download on the workflow run.
To publish again without a merge, run the Android workflow by hand on `main`.

## Credits

Film and TV data and streaming availability from [TMDB](https://www.themoviedb.org) and
JustWatch. This product uses the TMDB API but is not endorsed or certified by TMDB.
