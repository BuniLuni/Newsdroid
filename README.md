# NewsDroid

A newsboat-style RSS/Atom reader for Android (Kotlin + Jetpack Compose, no third-party libraries).

## Build
Open this folder in Android Studio (Koala or newer), let Gradle sync, press Run.
Or: `gradle assembleDebug` (Gradle 8.7+, JDK 17, Android SDK 34).

## Use
- `a` add feed (or share a feed URL from your browser to NewsDroid)
- `r` reload, `R` reload all, `A` mark read, `n` next unread, `N` toggle read, `o` open in browser
- `j/k` move, `ENTER` open, `q` back. In an article: `J/K` next/prev article, space = page down
- Touch works too: tap rows, tap the blue hint-bar commands, long-press a feed to delete it
- Feeds and articles are cached in the app's private storage
