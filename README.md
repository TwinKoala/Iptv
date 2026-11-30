# Streamer IPTV (Google TV Streamer)
Design: glass top bar, hero, 16:9 shelves, favourites with Now/Next, search, settings, live player with guide.
Works with Xtream Codes logins or a full M3U link (M3U has no TV guide / weather needs internet).

Build: open in Android Studio > Build > Build APK(s). Preview: Device Manager > create a TV device > Run.
Install: enable network debugging on the Streamer, then `adb connect <ip>` and `adb install app-debug.apk`.

Remote: arrows move, OK opens/plays, HOLD OK on a channel/movie/show = favourites menu, Back = exit.
Live player: Up/Down change channel, OK shows the guide (fades after 3 s), Back leaves.
