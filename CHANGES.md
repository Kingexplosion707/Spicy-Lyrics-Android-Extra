# Changes in Spicy Lyrics Plus

Spicy Lyrics Plus is a modified version of [Spicy Lyrics Mobile](https://github.com/spicylyrics/mobile) 0.20.1 by TheX24 and contributors. As the [AGPL-3.0](LICENSE) asks of modified versions, this file lists what was changed and when. The original's own history is in its [releases](https://github.com/spicylyrics/mobile/releases).

## November 2026 — based on Spicy Lyrics Mobile 0.19.0

Modified by Behnoud.

### Identity and privacy
- Renamed to **Spicy Lyrics Plus**, with its own application ID (`com.behnoud.spicylyrics`), so it installs beside the official app.
- Usage statistics switched off in release builds (they went to the original author's server).
- In-app updates, the changelog and the source link point at this repository.

### Live wallpaper (`wallpaper/`)
- The home screen as the now-playing screen: Spotify Canvas (or the Apple Music animated cover, or the blurred cover) behind the cover and the song's name, at full frame rate with a 6 px GPU blur.
- Lyrics drawn by the app's own renderer with the app's lyrics style, size, font and effects; translated and romanized as in the app.
- Automix-style cover transition on song changes (the old cover stays put until the new one arrives, videos fade out and in, and the players start and stop off the main thread); a big centred cover for songs with no lyrics; an optional picture while nothing plays.

- Fixed (December 2026): the Canvas and animated cover stood still, here and on the always-on display, until the app was opened. The app's word that the music was paused outlived its screen; the wallpaper and display now go by what they hear from the player themselves (`MusicPause`). A Canvas that couldn't be looked up with the screen just off is asked for again.
- Fixed (December 2026): the unlock animations froze or never played, most often with the music paused or after the always-on display. Every unlock now plays from the locked look to the usual one, whatever order Android tells of it in (`UnlockTracker`), and a little slower so it outlasts the lock screen's own.

### Reliability (December 2026)
- Lyrics that couldn't be looked up at a song's start (no network for a moment, a source down) are asked for again a few times while it plays, on the wallpaper, overlay, always-on display, lyrics notification and widget; before, they stayed missing until the next song.
- The wallpaper, overlay and always-on display connect to the players as soon as Android gives the app access, after a restart or an update too, not only once something else starts them.
- The updater looks for a new version each time the app comes to the front (at most every six hours), not only when it starts afresh, and a check that couldn't reach GitHub no longer counts as one.
- The always-on display keeps its weather and next alarm current while it stays up; the wallpaper's own settings page scrolls; a sleep timer set just as the last one ends isn't cut off; the music haptics tile no longer crashes when Android won't let it start.

### Lighter on the phone (December 2026)
- The status bar lyrics draw each line's text and glow once and keep them as a picture; a frame only moves the fill along, and between words, lines and songs the bar asks for no frames at all. The next line is laid out ahead of its turn.
- The Canvas behind the always-on display, and behind the lyrics screen with Canvas blur under 100%, is blurred at a quarter of the size and stretched back (`stretchedBlur`), as the wallpaper's already was. The always-on lyrics draw at most 60 frames a second.
- The timeline, the floating window's song card and scrolling titles redraw as often as they visibly move instead of every frame, and the edge visualizer's line is one rounded rectangle to the GPU instead of a path of hundreds of points.

- The whole phone lagging while music played, found in a recording of one: the light round the edge was painted by the processor, five pictures as large as the screen for each of its frames, and since Android draws all of an app's windows on one thread, the control centre, the notifications and the status bar lyrics waited behind it. The light is now one sheet the graphics chip draws by itself (`EdgeMesh`), with softer glow and the same styles.
- The live wallpaper draws at most 60 frames a second, with its lyrics, videos and light on the same ones; before, each asked for its own, up to what the screen can show. **Frames a second** (Settings → Device → Live wallpaper) makes that 30 or as many as the screen shows, and power saving has **Fewer frames**.
- What's behind the control centre leaves the drawing to it: the wallpaper, the edge light, the lyrics over other apps and the lyrics screen draw less while it moves and rest under it once it's open (`ShadeCover`). It asks for the screen's fastest rate for itself, and the lyrics in its player draw as often as on the lyrics screen. A Canvas or animated cover is no longer drawn into a screen nobody can see.
- What the app asks the player and Android for while music plays no longer holds up what's being drawn. The player's last word is kept instead of read back (Spotify sends dozens of updates at every song change), the regular look at the player, the lyrics' notification and the haptics' are done from another thread and only when something changed, and the always-on display gathers notifications only while it's up.
- Hearing a song for the haptics takes a tenth of the work: the phone's decoder is handed hundreds of pieces of the song at a time (Android 15 and later), on a thread that gives way to anything being drawn. A minute of sound took a Pixel 10 11 seconds of processor time and takes 0.8 now.
- A Flipper Zero that isn't around is looked for gently: two looks at full power, then lighter ones up to a minute apart that only wake the app for a Flipper. Before, the radio listened at full power more than a third of the time, all day, and Android was asked the name of every device it heard. **Look again** in the notification looks at once.
- An update arrives compiled. Android left that to some night on the charger and every update started it over, so for a while after each one the app was interpreted: slower, warmer, and stuttering wherever something ran for the first time. What to compile is now inside the app in the form Android 15 and later read while they install it, the app's updater hands it to Android 9 to 14, and it names the whole app (the edge light and most of the lyrics screen's own code were missing).

- The lyrics screen works out and draws only the lines that change. A line at rest is handed over as it was, a word's fill is made anew only when it moved, credits below the screen aren't drawn, and with the blur off a resting word costs one drawing instead of two. The step that moves the lyrics takes about 2 to 13 times less time than before and makes 4 to 21 times less garbage (measured on a computer, not a phone), with the same picture.
- Rendering lyrics again (a changed setting, a chosen file) and reading saved lyrics happen off the main thread. The up-next card, song transitions and motion lyrics no longer wake while the app is in the background. The player of an animated cover or Canvas is put together on its own thread, so a song change doesn't wait for it.
- The listening stats add a line to a file for each song instead of writing the whole history again; the widget, and the window each time it comes to the front, read the one setting they need instead of all of them; the live haptics work out their status only while the settings page shows it.

### Handling the lyrics (December 2026)
- **Hold a line** for its menu: play from it, repeat it (or everything up to another line), copy it alone or with its translation, keep it in Saved lines, share it as a picture, or look it up on Genius. Settings → Controls sets it back to copying, or to nothing (`ui/lyrics/LineMenu.kt`, `LyricsLoop` in `:core`).
- **Find in lyrics** (under More): any words, in the lines, the romanization or the translation, whatever their accents, capitals and punctuation (`LyricsFind` in `:core`).
- **Pinch** the lyrics to change their size, and **double-tap** a side to skip back or ahead. **Skip buttons** beside play, 5 to 60 seconds; the **time left** on the timeline, which also shows the part that repeats; tapping a line to go to it can be switched off.
- **Words** (Settings → Lyrics): every word in small letters or capitals, strong language hidden as f••• or ••••, with words of one's own to hide, no commas and full stops at line ends, and a countdown beside the dots of an instrumental break. They count wherever the lyrics show (`LyricsWording` and `StrongLanguage` in `:core`).
- **Keyboard keys**: Space or K plays and pauses, J and L skip, P and N change the song, C goes to the chorus, R repeats the line, T and A show the translation and romanization, + and − change the size, F or / finds words, Q and the comma open quick settings and Settings. Settings → Controls lists them while a keyboard is connected (`LyricsKey`).
- **Holding the app's icon** offers Search lyrics, Music nearby, Saved lines and Listening stats (`AppShortcuts`).

### More of what was there (December 2026)
- **Your looks** (Settings → Lyrics): how the lyrics screen looks (lyrics, background, cover, layout) kept under a name, up to 40, to switch between, change, copy and paste as text, or take in turn with a new one for each song; a step back, and everything back to how it came (`ui/settings/OwnLooks.kt`).
- **Background**: how fast the moving backgrounds flow (25 to 300%), how strong the colours are (0 to 200%, for the Canvas and animated cover too) and how far the default background swirls the cover's colours (`ui/background/BackgroundFeel.kt`).
- **Share lyrics**: six looks (the cover blurred or as it is, its colours, one colour, black, white) in four shapes (post, square, story, wide), centred, with the translation, in your lyrics font, with or without the app's name, and saved to the gallery on Android 10 and later.
- **Sleep timer**: after any length from 5 minutes to 8 hours, or after some songs; fading out for up to 5 minutes; waiting for the song to end; more time from its notification (`SleepCountdown` in `:core`).
- **Listening stats**: time listened by day, week or month and by hour of the day, days in a row, new artists, the top 50 songs and artists by time or by plays, the top five shared as a picture, and a copy of the history to keep and bring back.
- **Saved lines**: searched by line, song or artist, shared as a picture, and copied to a file and back.
- **Lyrics Manager**: sorted, counted, searched by album too, and backed up as one .zip that it takes back. **Save lyrics as a file** has word-by-word and line-by-line .lrc, .srt, .ttml and plain text.
- **Always-on display**: only while music plays, off after a while with nobody touching it, and off at night between two times (`aod/AodHours.kt`).

### Fixed (December 2026)
- The seam across the lyrics where the controls' shade starts. In low performance mode and before Android 12, lyrics ran under the controls; they fade out above them now.
- Jump to the chorus and the chorus marks on the timeline ignored the lyrics' delays.
- A song on repeat counted as one play and one ListenBrainz listen, anything over 20 minutes counted as 20, and a player that dropped its song for a moment made it two plays.
- The sleep timer left the volume down when the music was paused while it faded, and one waiting for the end of the song stopped the music as soon as the player dropped its song for a moment.
- Lyrics saved as .lrc on a phone set to Arabic or Persian had times no other app could read.
- A moment when Spotify was too busy to renew the account's sign-in signed it out, and one without network took the song playing on another device off the screen.
- Skipping a song, or losing the connection, while its animated cover was being looked up left that album without one for a month. It's looked up again the next time it plays now, and every album without one is asked about once more.
- NetEase's word-by-word lyrics left out every word that opens with a bracket, so a backing vocal lost its first word or all of it.
- A moment when Genius was too busy counted as the song having no romanization for a day, and a song's name in its own script that couldn't be looked up for the Chinese catalogues wasn't asked for again until the app was restarted.
- Changing the live haptics' sensitivity or strength did nothing until they were switched off and on.
- With the controls hidden and a pop-up open, the first press of a remote's or gamepad's button was lost. Connecting a keyboard or gamepad closed whatever was open.
- Windows app: the line just sung vanished until the next one started, and with the blur off every line but the one being sung was missing; a space typed in a search field paused the music, and holding Space or Page Down played and paused or skipped songs over and over.

### Music nearby (`nearby/`) (December 2026)
- Live lyrics for the music playing in the room (Settings → Music nearby, the "Nearby lyrics" Quick Settings tile, or **Listen nearby** on the empty lyrics screen). Off until it's started; its notification shows it's listening and stops it.
- The song's name comes from the Pixel's Now Playing (its notifications), from the phone's own recognizer asked straight away where Shizuku allows it, or from the songs heard before. None of them say where in the song the music is, so the app finds that itself: it matches what the microphone hears with the song's official audio, on the phone (`native/src/nearby.rs`), and checks again every 20 seconds or so.
- It follows a skip or another song, holds when the music stops, and rests while the phone plays something itself or its screen is off. Where the place can't be found, a tap on the line being sung sets it. **Lyrics earlier** and **Lyrics later** nudge the timing.
- What the microphone hears isn't saved or sent by the app; asking the phone's recognizer sends a few seconds to Google, as the Pixel's own search button does, and can be switched off.
- **Songs heard**: a list of the last 300 songs heard in the room, with when and how often. Tap one for its lyrics, to play it or to copy its name. It stays on the phone, and can be cleared or switched off.
- How often the microphone checks the music (every 10 to 90 seconds) and how long it goes on without any (10 minutes to for ever) can be chosen. After half an hour of quiet it listens less often.
- Quicker to find a song and its place: it takes whichever answers first, Now Playing or the phone's recognizer, and matching a song takes less than half the work.

### Control centre (`shade/`) (December 2026)
- A panel in place of the phone's notification shade and quick settings, off until it's switched on (Settings → Control centre). It follows the finger down from the status bar, and also opens when the phone's own shade is opened another way.
- Five styles, each light and dark: **Liquid glass** (clear slabs that bend what's behind them at their edges, drawn by a shader), **Material You** (the wallpaper's colours, shapes that change as they switch on), **Spicy** (lit by the song's cover), **Frost** and **Midnight**. Accent, clearness, corners, what shows behind the cards and how it opens are adjustable.
- A music player with the song's Canvas, the animated cover and the app's word-by-word lyrics, in three sizes, with the queue, the player's own like and shuffle, a wave for a seek bar, and a swipe to another player.
- 54 tiles of its own, any app on the phone as a tile that opens it, and other apps' tiles, in three sizes, dragged about in an edit mode. What Android keeps for its own shell (Wi-Fi, mobile data, Bluetooth, hotspot and the like) switches through Shizuku (`ShadeHelper`, one process of the shell's that answers every tile while the panel is open), and each tile shows what the phone itself says, also when it's switched elsewhere. A tap never opens Android's settings instead: a tile that needs Shizuku, or that didn't switch, says so. Holding a tile opens its page.
- Notifications sorted by kind, by app or by time, stacked by app and conversation, with replies, a button for login codes, progress, undo, snooze, apps kept on top or made quiet, and what was cleared lately.
- The status bar itself can take a sideways swipe (brightness, volume, song), a double tap and a hold.
- More to put where you want it: any app from a grid with a search (the pencil, then Any app); tiles for VPN, auto brightness, Android's always-on display, the lyrics notification, saved lines, listening stats and the assistant; a double tap or a hold on the status bar can also go back a song, listen for music nearby, switch the ringer, Do Not Disturb, auto-rotate or the dark theme, or open just the notifications, and says what it switched; and a swipe that snoozes a notification does so for 15 minutes up to a day.
- About 90 choices in eight pages (Settings → Control centre), with today's look as the default: whole looks to start from, three of one's own to keep, and a look copied or pasted as a line of text (`ShadeLooks`); tint, glow, edges, blur, dimming, font, text size; space, sides and how low it starts; the clock's size, boldness, hours and seconds, a line of one's own, and what the top row has; tiles' shape, colour, height and rows, and which volumes get sliders; the player's cover (a turning record too), seek bar and colours; notifications' room, lines, swipes, privacy and what they show; and how fast, bouncy and far the pull is. Choices are read once when they change, not while it draws.
- Two panels, as on an iPhone (Settings → Control centre → iPhone-style panels, off as it comes): the controls come from the right of the status bar and the notifications from the left, both in liquid glass. A grid of round tiles with larger pieces for the connections, the player, the lyrics, brightness and volume, that can be moved, resized, added and taken off; pages for the music and the connections; and a sheet with a large clock, the lyrics being sung, the player and the stacked notifications. The song's Canvas or moving cover plays behind either, and the line between the two sides can be moved (`DuoControls`, `DuoNotes`, `DuoLayout`).
- Smoother to pull, scroll and touch: the panel is put together ahead of time and drawn out of sight as a finger lands on the bar; its glass is drawn once instead of for every frame of a pull; whatever asks the phone, the player or another app for something does it away from the thread that draws; buttons, sliders, icons and notification cards take much less work; and the picture of the screen behind it is read straight from memory in Rust (`native/src/screen.rs`).
- **Bend** (Look → Cards and glass, Android 13 and later): how much the liquid glass bends what's behind it at its edges. The glass was meant to do this from the start but never got its picture. It's off as it comes, which is how the panels have looked all along; the look Clear water has it on.
- Fixed: the plain colour behind the panel when a finger came back to the bar within a third of a second; a button that stayed pressed in when it was switched off under the finger; the wide sliders, which were meant to swell a little while held and didn't.
- Lighter while it's open: the battery, the next alarm, the headphones and the tiles follow what the phone announces instead of all being read again every second and a half, a tile waiting to switch asks only about itself, and the clock turns as the minute begins. The seek bar's wave is a strip of points the graphics chip fills in by itself (`WaveStrip`), where the processor painted a new line for each of its steps, and so is the turning record.
- Fixed: after a tap on a chip, clearing them all cleared the kinds that weren't showing too; with quiet notifications left out, their chip still showed and did nothing, and they were counted. The buttons under a notification say whether its app is kept on top or made quiet. The flashlight's slider opens at how bright the light is, not at full. Holding a tile of the app's own opens its page in the settings. The player names the headphones that play, not some that are only connected, and what a gesture on the status bar couldn't do is said even with no panel open.
- It stays off the lock screen, pinned apps, Emergency screens and the Oneiro blocker's cover. A crash takes it off the screen, and after two close together it stays off until it's switched on again. While it's closed it listens for windows opening and nothing else.
- Fixed: a switch that had worked could be taken for one that failed, which opened Android's settings (the hotspot most often). A notification swiped away quickly could stay stuck half off the screen. One swiped fast and braked at the end could spring back, and a pull like that could close instead of open (`Heading`). A quick swipe on a busy phone now counts all the way to the lift (`sideways`). With only the camera blocked, the microphone showed as blocked too. A bundle's header came up by itself after the last of its notifications was cleared.

### Lyrics overlay (`overlay/`)
- **Word effects** for the status bar lyrics (December 2026, `BarVoice`): the words of the line and of the backing vocals rise, swell, glow and fill as on the lyrics screen, moved by its animator and drawn by its renderer, in the style picked there (Spring or Bloom), with held words going letter by letter. Adjustable from 0 (only the fill, as before) to 200%. They rise about as many pixels as on the lyrics screen, with room kept over the line for it, and the bar rests once they're still.
- Fixed: a line written from right to left (Persian, Arabic, Hebrew) ran from the left of the camera to the right in the status bar. It now starts right of it.
- **Line animation** for the status bar lyrics (December 2026, `BarMotion`): how a line, or a page of a long one, gives way to the next. Cascade (the words drop in one after another), Roll, Slide, Zoom, Flip, Fade or None, with an adjustable length; a line sets off a little before it's sung, once the last is done, so it has arrived by its first word.
- **Status bar lyrics** has a page of its own (December 2026): the text's size, both sides of the camera or one of them (the line runs on from the left of it to the right and turns the page when it's too long, never under the camera), its left and right edges and how far up or down it sits, and the backing vocals and translation as smaller rows under the line where the bar has room (`StatusBarRoom`). Changes show at the top of the screen as they're made.
- The lyrics floating over other apps, from the app's own lookups and renderer. Window behaviour (dragging, locking, touches passing through, keeping its place, hiding when paused, notification controls) adapted from AirLyrics (MIT).
- A status bar style that fills word by word; with Shizuku, the status bar clock hides while it shows.
- Colour (presets or from the cover), glow and glow strength, text brightness, lyrics and backdrop opacity, size, width; hides in landscape and on the home screen.

### Screen edge visualizer (`edge/`) (December 2026)
- Light round the edge of the screen that moves with the music and fades away without it, on the live wallpaper and the always-on display, each switched on by itself (Settings → Device → Screen edge visualizer). Eight styles: Fade, Spectrum, Wave, Bars, Dots, Corners, Chase and Beat; coloured from the cover, as a rainbow, in one of eight colours or in one of your own.
- It follows the phone's own rounded corners and stops short of the camera (or rings it), with its thickness, glow, reach, gap from the edge, corners, brightness and movement adjustable, and a preview that shows them.
- **Sides** picks where it shows: all round, left and right, top and bottom, or only one of the two ends. **Softness** makes it settle slowly or snap, **Colour drift** sets how fast the colours move round (or holds them still), and over every app it can draw 30 frames a second, 60, or as many as the screen shows.
- Lighter: the outline and everything that stays the same from frame to frame is worked out once. Each frame leaves about a seventh as much for the phone to clear up after it (2 KB in place of 15).
- It moves to the sound the phone plays where Android shares it (its microphone permission), else to when the lyrics' words start. On the always-on display it draws at half the frames, shifts each minute against burn-in, and rests with the battery saver; on the wallpaper, Power saving can stop it.
- **Over every app** (`EdgeOverlayService`): the same light, in every style, over whatever is open and for any sound the phone plays. It waits for Android to say an app has started playing, listens only then, shows once there is something to hear and goes a moment after it stops. It draws in strips along the edges that are lit, so nothing lies over the middle of the screen and touches go through; it rests with the screen off, on the lock screen and with the battery saver, and Android keeps it under the keyboard.
- **Follow the sound of** (`LaptopSound`, `LaptopTalk` in `:core`): this phone, or, through Orbit Hub on a paired laptop, Spotifast there or everything the laptop plays. The laptop sends only how loud each part of the sound is and its beats, sealed, over the home network or the phone's hotspot; while it's off or quiet the light follows the phone. They pair once by comparing six digits and find each other by themselves after that. The phone listens only while the light could show, and **Show it later** makes up for Bluetooth speakers on the laptop.
- Fixed: paused in another app, the wallpaper kept the last frame it had drawn, edge and all, until music played again. It now draws a few frames as it comes back on screen.

### Windows screen saver (`desktop/compose` `desktop/saver/`, `desktop/native/`) (December 2026)
- Left alone for 5 minutes (adjustable) while music plays, the lyrics, cover and a dim clock fill the main screen over bars that follow the sound playing; the other screens show a big visualizer in the cover's colours. Without music the visualizer fills the main screen too, under a dim clock, and follows any other sound; it changes to the lyrics when music starts and back a minute after it stops. It never plays or resumes anything. A key or the mouse ends it. Not on battery (unless allowed), and never over something full screen.
- Keeps the screen and computer awake while music plays or the visualizer hears something, up to a minute after; opens quietly at sign-in; closing the window leaves the app in the tray. Each can be switched off under Settings → Device → Screen saver (the tray goes with the screen saver).
- `desktop/native` is a small Rust library (sound capture, idle time, full-screen and battery checks). Building without Rust leaves the screen saver out.
- Fixed: covers from Windows players weren't read (`media-sessions.ps1`).

### Always-on display (`aod/`)
- Fixed: the pill of a notification coming in sat on the camera, under its light ring and whatever else is drawn there, with the clock showing through it. It now drops in below the camera, solid, and what's behind it darkens while it's there.
- Fixed: a notification posted again with nothing new to say (a system notice, a download) came in again each time, and so did ones Android keeps silent. The pill also has an icon when the app's own can't be read, and keeps its words as it fades out.
- **Off in a pocket** and **off face down** (on by default), and **off lying on its back** (off by default): the display goes dark and lets the screen turn off, and comes back by itself once the phone is out or turned over (the proximity and gravity sensors run only while the screen is off and it's waiting, for half an hour at most).
- Smarter auto brightness: opens at the light it last settled on, brightens within a second when the light rises, dims only after the room has stayed darker for a few seconds (a hand over the sensor or a passing shadow no longer dims it), ignores small flickers, and while saving battery never goes past 60%.
- The lyrics, time and song on black over the lock screen when the screen turns off, with burn-in shift, dim levels, optional Canvas background and playback controls.
- The lyrics screen's own always-on mode works without ambient mode, playing or paused.
- **Player look** (Settings → Device → Always-on display → Look): the lyrics screen's player, dimmed: the cover blurred behind (or the Canvas), a small clock, the cover beside the song, the lyrics in the app's own look, and the progress bar.
- Around the music, as Android's own always-on display: the **weather** (Open-Meteo, from the phone's last rough position, off until switched on), the **next alarm**, the **notification icons** of apps with something waiting, the **battery**, and **silent / Do Not Disturb**; each its own switch.
- **Double-tap to leave**, and **only while charging**.
- The controls carry the player's own **like** button and **shuffle** (or repeat) beside previous, play/pause and next, when it offers them; the player look's cover plays the record's **animated cover** when Animated cover is on (not with the battery saver).
- Comes up only once the screen is really off: a double press of the power button (or the camera gesture) that turns the screen straight back on no longer brings it up.
- **Auto brightness** from the light sensor (on by default; `AodBrightness`): in the dark it goes dimmer than the screen's own lowest by dimming what's drawn, and brighter in daylight, with a **Brighter or dimmer** shift; without it, a **Brightness** slider from 0 to 100 replaces the old dim levels.
- Tapping the **notification icons** opens a list of what's waiting (app, time, title and a line of text; private ones, or all of them when the lock screen hides what notifications say, show only their app); tapping one unlocks and opens it.
- **Clock** styles (Thin, Bold, Stacked, Outline and **Liquid glass**) and a **Clock size**.
- On Pixels, **hold the fingerprint sensor to unlock** (on by default; `AodFingerprint`): a finger resting on the sensor leaves straight for the lock screen, with no animation, so it unlocks.
- Unlocking with the fingerprint or face while it's up now leaves it at once, instead of it staying over the unlocked phone.
- Holding the fingerprint sensor now brings up Android's own unlock over it (its fingerprint prompt, or the PIN with the fingerprint still accepted). **Fingerprint spot**: where the sensor is is read from the phone through Shizuku (`dumpsys fingerprint`) or set by touching it once, instead of guessed.
- With what notifications say hidden, opening the list asks for a face or fingerprint in Android's own prompt, then shows them until it closes: the lock screen's face unlock doesn't run under it.
- **Hide what notifications say until unlocked** (on by default): the list shows only each app until face unlock (or the fingerprint) unlocks the phone, then what they say, though the lock screen is still up.
- **Add to playlist button** with the controls (Spotify): adds the song to the playlist it's playing from (one Smart Shuffle slipped in, say), unless it's there already. Signs in with your own Spotify app's Client ID (PKCE, no secret), asking only to read what's playing and to add to playlists; Spotify allows it for your own and shared playlists (`spotify/SpotifyAccount.kt`).

- Turned sideways (a tablet, a kiosk, a phone on its side), the always-on display puts the clock and song on the left and the lyrics on the right.
- Other apps can open it as a screensaver (`com.behnoud.spicylyrics.action.SHOW_AOD`); opened that way it keeps the screen's own brightness. Kiosk Satellite Plus uses it.

### Now playing for other apps (`kiosk/NowPlayingProvider.kt`)
- A content provider (`com.behnoud.spicylyrics.nowplaying`, behind the `READ_NOW_PLAYING` permission) gives the song, where it is, its timed lyrics, its animated cover and its Canvas, so Kiosk Satellite Plus can show them. It follows the player only while something reads it.

### Battery saving (`power/`)
- The battery saver's rules can also kick in **below a battery level** you pick (while not charging) or **always**, not just with the phone's battery saver; the wallpaper's and always-on display's battery saving follow the same switch.
- Two more things it can rest: **hearing songs' audio** for the haptics, and **fetching lyrics ahead** for the next songs in the queue.

### Haptics (`haptics/`)
- **Quiet face down** (on by default): no music vibrations while the phone lies on its screen.
- **Texture**: each pulse falls into a soft rumble that rises and falls with the music's loudness until the next one (Android 16 envelopes, or amplitude waveforms), instead of stopping dead; a Texture slider sets how much.
- **Haptics from the song itself** (off by default; Settings → Device → Haptics): downloads the playing and next song's official audio from YouTube Music (the label's own track, or the official video at the exact same length), hears every kick, snare, hi-hat and note in it with its real strength and brightness, lines it up with the Spotify analysis (dropping it when it doesn't fit: another recording, an intro, cuts), keeps only what was heard and deletes the audio. About 1.5 MB a song, over mobile data unless turned off. Gentle on YouTube so it never gets blocked: one song at a time, 25–40 s apart, at most 20 an hour and 150 a day, only the playing and next song, songs without a match not retried for two weeks, and a refusal rests it for half an hour, doubling up to a day (`haptics/heard/`, `AudioOnsetAnalyzer` in `:core`).
- Melodies without drums are felt note by note: every note the analysis hears start (fast arpeggios included, down to 65 ms apart), firmer the louder it is, and sharper the higher and brighter it sounds, so a line climbing or falling is felt climbing or falling.
- The sensitivity also brings in the smaller sounds around the drums (hi-hats, percussion, bass notes, stabs) as light ticks.
- Each kind feels different: kicks a deep, strong boom; snares a bright double crack; hi-hats a faint tick; sung words a soft swell; each in its own strength range, and only the big hits ring on into the texture, fading.
- Pulses snapped to measured drum onsets, downbeats and sung onsets; lyric pulses for line-timed lyrics laid out word by word; unsynced lyrics and interludes give none.
- Precise last-millisecond timing in the haptics loop; drops land where the score puts them.
- Android 16 sharpness envelopes, with each pulse's sharpness from the song's timbre.
- Power saving can stop the haptics too (in the app and in the background), with the phone's battery saver or always; the background service then skips each song's analysis until they're back.
- **Haptics to the phone's sound** (off by default): vibrates to what the phone plays (films, videos, games) while Spotify isn't playing, heard through Android's output visualizer; it reads a few times a second once it's quiet. **Haptics to music nearby** (off by default): vibrates to music on someone else's speaker through the microphone, resting while Spotify plays on the phone. Each its own switch, with a sensitivity; both need the record-audio permission and record nothing (`LiveHapticsService`, `LiveBeatDetector` in `:core`).
- The live haptics now feel the kicks in a real mix (over a held bass line and chords, where they were missed), read the phone's sound at the same level at any volume, use the microphone unprocessed where the phone allows (the voice clean-up turned music down), start listening only once they're running in the foreground, and say in their notification what they're hearing: hits felt so far, or why they can't hear.
- **Haptics to the phone's sound** now hears it through Android's audio capture (its "start recording or casting" prompt, asked when it's switched on), which works where the visualizer gets nothing, as on a Pixel or with Bluetooth audio; declined, it falls back to the visualizer. Settings show a **Live haptics** status with a loudness meter and the hits felt, and a microphone permission turned down for good opens the app's Android settings.
- The live haptics keep going: a source that stops handing over sound (a failed read, the microphone taken for a moment) starts again by itself within seconds; they keep the processor awake for a minute after the last sound, so the screen going off doesn't stop them; and when Android stops the capture (the screen locking, say), the notification says so and a tap asks to allow it again.
- **Notification animation** on the always-on display (on by default): when a notification comes in, light runs round the screen's edge and a pill drops in with its app (and what it says, as the lock screen would show it); tap it to open. The notification list now holds every notification, scrolling within half the screen, and stays open while it's scrolled.
- A song with no lyrics shows its cover large on the always-on display, in the lyrics' room (with its animated cover, if any), as the wallpaper does; in the player look the small cover beside the song steps aside for it.
- **Unlock animation** for the live wallpaper (Device → Live wallpaper, off by default): Zoom, Rise or Focus. While the phone is locked the wallpaper holds a locked look (zoomed in, lowered or blurred, and dimmed) and springs to its usual look once it unlocks (`UnlockMotion`). Android doesn't tell a wallpaper how far along the unlock swipe is, so it plays when the unlock lands rather than following the finger.
- **Motion lyrics themes** (Lyrics → Motion lyrics theme): 21 looks, each with its own compositions, entrances, word effects, accents, type, background shapes and colours: Bubblegum, Street, Velvet, Stadium, Inferno, Daydream, Neon Night, Campfire, Fiesta, Idol, Smoky Club, Cinematic, Island, Heavenly, Retro Arcade, Noir, Sunset Drive, Ocean, Galaxy, Comic, Valentine and Frost. **Auto** (the default) picks one by the song's genre, found through the iTunes Search API (hip-hop plays as Street, metal as Inferno, dance as Neon Night, K-pop as Idol, and so on); Classic keeps ivLyrics' own look.
- 13 more motion lyrics themes, made for the music this phone plays most: Trap House, Cloud Rap, Drill and Phonk (hip-hop), After Hours and Blonde (R&B), Psychedelia, Bedroom Tape and Witch House (indie and alternative), Blocky and Nocturne (game music, scores, ambient), Grunge Tape (rock) and Oddball (pop). Auto now picks among each genre's themes, the same one every time for a song: hip-hop among five, R&B, alternative, electronic and ambient among three or four.
- Motion lyrics play the whole song without switching to Spicy's lyrics in the middle, show **translations** under the moving type, and show Spicy's **interlude dots** between vocals. **Merge with Spicy's lyrics** (Lyrics, under Motion lyrics) shows Spicy's word-by-word lyrics with their glow under the motion lyrics, each in its own space. The wallpaper's black band over motion lyrics is gone, and the page's edges fade into what's around it.
- Motion lyrics take their colours from the album cover, have a **shade** setting (Lyrics → Motion lyrics shade), and an **ivLyrics** Quick Settings tile turns them on and off.
- **Word by word** (Settings → Lyrics, on by default): songs timed only by the line light word by word on worked-out word timing (motion lyrics leave these songs to Spicy's lyrics).
- Motion lyrics fade out at all four edges, so they no longer sit in a box on the always-on display or wallpaper.
- **ivLyrics** built in (from ivLyrics Android's own code, Android 8+): **motion lyrics** (Settings → Lyrics; word-synced songs as moving type on the lyrics screen, wallpaper, overlay and always-on display, other songs keep the usual lyrics), **vinyl mode** (Now Playing), the song's **music video** behind the lyrics (Background), **furigana** for Japanese (Romanization & Translation) and the **ivLyrics source** with its community syncs (Sources).
- Vinyl mode has a close button and closes with Back, so it can't trap the screen.
- **Search lyrics** (from ivLyrics Android 2.0.23): find a song by its title and artist and follow its lyrics with nothing playing, on the app's own timer, with play, pause, the timeline and Previous (start again). Open it from the "Waiting for a song" notice or Quick settings. The lyrics screen, wallpaper, overlay, always-on display, widget and island follow the searched song like a player; it gives way when a player starts a song of its own. ivLyrics' own code is now at 2.0.23.
- **Motion lyrics from ivLyrics Android 2.0.24–2.0.26**: every voice of a duet shows, fewer hard hits and many new entrances, letter effects, camera moves, compositions, exits and interlude scenes, long words split, lines kept in frame, smoother accents and entrances, and translations that step aside after their line. New **comfort** settings (Lyrics › Motion lyrics: Motion intensity, Camera rotation, Photosensitivity-safe) apply on the lyrics screen, wallpaper, overlay and always-on display, and **Direct again** (there and in Quick settings) gives the playing song a new edit. The motion lyrics settings moved to their own page under Lyrics. ivLyrics' own code is now at 2.0.26.
- Motion lyrics can be turned off in each place on its own (app, wallpaper, overlay, always-on display), and with Merge with Spicy's lyrics on, the lyrics screen keeps Spicy's lines above the controls instead of under them.
- The SuperShade Plus live activity was removed.
- **Follow your Spotify account**: with a Spotify sign-in (Settings → Sources), the app shows what the account plays even when Spotify is not open on the phone, such as on another device, with play, pause, skip and seek.
- **Lyrics on the Essentials island** (on by default, Device → Lyrics notification): an island provider for Essentials. Once allowed in its Island settings, the pill shows the cover and the line being sung, scrolling a few words at a time with the singing so long lines fit, and stays there ahead of Essentials' own music player while playing; expanded, over the song's Canvas with the animated cover, it shows the lyrics word-synced with background vocals, second singers and translations, the progress and the controls. A tapped line or progress moves the song; the cover opens the player. It publishes only when the line changes and draws per frame only while expanded and playing (`island/`, with the Essentials island SDK bundled).
- Version **0.20.0**.

### Lyrics screen
- **Jump to the chorus** (Controls → More Buttons → Chorus button, on by default): a button that jumps to the next chorus (a moment before it), found in the synced lyrics as the run of lines the song repeats most, matching lines sung a little differently ("we're" for "we are", an added "yeah"); each time it's sung shows as a faint span on the timeline (`ChorusFinder` in `:core`).
- **Flip to pause** (Device, off by default): laying the phone on its screen pauses the music, turning it back over within half an hour plays it again. Only a flip counts, never music started face down; the sensors run only while music plays or it may play again (`power/FlipToPause.kt`).
- **Share lyrics**: pick up to eight lines and share them as a 4:5 card (blurred cover, the song, the lines in large type), or copy them as text (`ui/share/`).
- **Sleep timer**: pauses the player after a set time or at the end of the song, fading the music out first (`playback/SleepTimerService.kt`, `ui/sleep/`).
- **Lyrics colour** for the lyrics screen, wallpaper and always-on display, and a **Glow strength** setting (50–300%).

- **Saved lines**: Share lyrics → Save keeps the picked lines with their song in Settings → Saved lines, to copy, share or remove (`quotes/`, `SavedLines` in `:core`).

### Looks and type
- **Font gallery**: 42 open-licensed fonts for the lyrics, downloaded from Google Fonts' GitHub repository when picked (`ui/settings/FontGallery.kt`), beside the font file picker.
- **Lyrics weight**, **Line spacing**, **Centre the lyrics** and **Other lines** (how bright the lines not being sung are), and a **Look** that sets them together.
- Lyrics colour: a **custom** colour and two-colour **gradients** down the lyrics.
- Background: **Your Photo**, and a **Background dim** over any background.
- Live wallpaper: a **landscape** layout (cover and song on the left, lyrics on the right), cover size or none, its own lyrics size and dim; its settings have a page of their own.

### Quality of life
- This song: **Copy lyrics** and **Save lyrics as a file** (.lrc, word by word where the lyrics have it; `LyricsExport` in `:core`).
- Holding a line copies it; the media **volume** in quick settings.
- **Listening stats** (off until switched on): top songs and artists counted on the phone from any player (`stats/`), never sent anywhere.

- **Lyrics transition** (Scroll & Sync → Song changes, on by default): on a song change the last song's lyrics fade into the next one's instead of vanishing while the new ones load, held still after a skip. **Keep the last lyrics until the first line**: when one song runs into the next (a crossfade, Automix, or the song ending), they stay, still moving, until the new song's first line. Both apply everywhere lyrics show: the lyrics screen, picture-in-picture, the wallpaper, the overlay (and its status bar line) and the always-on display (`SongTransition`).
- This song: **Share song** (its name and Spotify link) and **Look it up** on Genius or YouTube (`SongLinks` in `:core`).
- Keep the screen on **only while charging**.
- **Scrobble to ListenBrainz** (off until switched on with your own token): each song heard half of, or four minutes of, from any player, sent when it ends; what can't be sent waits and goes with the next (`stats/Scrobbler.kt`, `ListenBrainz` in `:core`).

- **Ready before it plays**: while a song plays, the next two in the player's queue are found and rendered in the background, so the wallpaper, overlay, always-on display and island show their lyrics the moment they start, with no lookup or parsing at the song change.
- Motion lyrics pause their page (no frames, no timers) whenever they're off screen: a hidden wallpaper, overlay or always-on display costs nothing.

### Spotify desktop (`desktop/spicetify/`)
- Spicy Lyrics Plus for the Spotify desktop app, as a Spicetify custom app with a Windows installer (`desktop-v*` releases): motion lyrics with every theme and Auto by genre, or word-by-word Spicy lyrics with background vocals and duets, from RMM Revival, Spotify's own lyrics and LRCLIB.

### Music Assistant (`musicassistant/`, `musicassistant/SpicyMusicAssistant.kt`)
- The Music Assistant app inside Spicy: its library, search, players and queue, opened from a button among the lyrics screen's controls or Settings → Sources → Music Assistant. It starts only when first opened.
- Fixed (December 2026): Android starting its media service by itself, before Music Assistant had been opened, crashed the whole app.
- Its Spotify songs play through the Spotify account signed in here (`spotify/SpotifyPlayRoute.kt`, on by default): on this phone, straight in the Spotify app (started if needed) instead of streaming through the server; on another player, on the Spotify Connect device Music Assistant made for it, so Music Assistant still shows them playing. Anything else plays through Music Assistant as usual.

### Lyrics sources
- **Media apps** (Sources): a switch for each app seen playing. One switched off is never followed anywhere in the app; film and TV apps start off, so a show gets no made-up lyrics.
- **Live captions** (off by default): when no lyrics source has the song, the captions of its YouTube video, word-timed from YouTube's automatic captions and re-cut at sentence ends (`network/data/providers/YouTubeLiveCaptions.kt`). Turned on in Settings → Sources or from the no-lyrics notice, after a disclosure of what is sent.
- The ivLyrics source no longer contacts ivLis Studio's servers (`lyrics.api.ivl.is`, `discord.ivl.is`, `ivlis.kr`), as they asked: its community syncs, OpenDB, creator profiles, cloud settings and music-video lookups are off, and its other sources still work (`ivlyrics/.../IvLisBackend.java`).

### Performance
- **Native code in Rust** (`native/`, the `spicy_native` library in the APK for arm64, 32-bit ARM and x86_64, 16 KB pages): the haptics' song-audio analysis and the background blur run there, called through JNI from `nativecore/SpicyNative.kt`. Each has a Kotlin twin with the same results (a test compares them on every build), used when the library isn't loaded. A three-minute song is analysed about 5× faster than before (the Kotlin twin, also used by the desktop app, about 2×: a half-size FFT for the real-valued audio, no sort or exp per frame), and the blur runs row by row with a lookup in place of divisions (about 2–3×).
- The live wallpaper's video background is blurred off the main thread (and off the video's own thread), and each sampled video frame is read four bytes at a time instead of one.
- The wallpaper, overlay, always-on display, notification and background haptics share one media-session follower instead of each running its own.
- The lyric clock outside the app no longer asks the system for the audio output on every frame; the delays are looked up when the song or player changes, or once a second, and where the sound goes by another thread (on the lyrics screen too).
- The overlay keeps its window (and its laid-out lyrics) for a while after hiding and rests completely while hidden. It draws at the screen's full rate with Smoother motion on, and at most 60 frames a second without it or while the battery saver caps it.
- The always-on display asks for the screen's lowest refresh rate and wakes once a minute for its clock instead of every second.
- Cover videos run their players on their own thread, so starting and stopping one never stalls a frame.
- The lyrics notification stops following the line while the screen is off and catches up when it comes back on.
- The shared media-session follower reads the player's cover only when its metadata changes, not on every playback update.
- The lyrics screen's paused timeline sleeps while the app is in the background instead of waking four times a second.

- The session followers (the lyrics screen's and the shared one outside it) hold what the player's callbacks give them and take a burst of updates once per 40 ms, instead of reading the metadata (with its cover), playback state and queue back from the player for each of the dozens Spotify sends at a song change or seek; they pick the session again only when a player's state changes.
- The lyrics screen draws at the screen's full refresh rate by default (the battery saver can cap it at 60 Hz), and the app ships a baseline profile, by which Android compiles the renderer ahead of time.
- Pull requests build the optimised (R8) APK too, so a release-only failure shows before it reaches main.

### Listening to stay in sync (`playback/ListeningSync.kt`)
- Off until switched on (Scroll & Sync → Song changes → Listen to stay in sync, which asks for record-audio): a little into each song the app hears what the phone itself is playing for some seconds (Android's Visualizer on the output mix, not the microphone), lays where its sounds start over the song's audio analysis from Spotify (`AudioAlign` in `:core`, with tests), and moves the lyrics to where the music really is, without touching the music. Three windows have to agree before anything moves. It keeps only loudness over time, in memory, and sends nothing. It takes the place of the resync after a song change (one or the other is on), and the battery saver rests it. Experimental: against a recording from a phone it found the audio to within 25 ms, but in a song with a steady beat a fit some beats away scores as well, so it often can't tell.

### Battery saver (`power/`)
- Settings → Device → Battery saver: while the phone's battery saver is on, the always-on display, the lyrics overlay, the lyrics notification and the background haptics rest (each its own switch, all on by default) and come back by themselves after.
- On the lyrics screen it can also let the screen time out despite Keep the screen on, draw at 60 Hz despite Smoother motion, and turn on low performance mode.

### Also
- A lyrics notification (the line being sung) for dynamic-island apps and Live Updates.
- Quick Settings tiles for the overlay and the always-on display; both, and the lyrics notification, come back after a restart or an app update.
- Version matching for LRCLIB and NetEase prefers the copy closest in length.
- **Song changes** (Scroll & Sync): after a song change Spotify can report a position a second or two from its audio and keep to it for the whole song (with Automix, a whole number of beats). So two seconds into each Spotify song the player is sent to where it says it is, plus about as long as it takes to answer, as tapping a line does, and its answer is its audio's position (on by default; `AutomixResync`). The lyrics screen and the background follower share one seek per song.
- Every two seconds while the music plays, the lyrics clock reads the player again and moves to exactly where it says (40 ms or more apart; no seek, no network), in the app and outside it.
- A new song no longer starts its lyrics late when the player reports its start before naming it (Spotify): the lyrics screen, wallpaper, overlay, always-on display, haptics and widget keep that report instead of starting the song from 0 when its name arrives.
- CI builds share one signing key and count their version up, so they install as updates: from the DEBUG_KEYSTORE_BASE64 secret, or else one made once and kept in the repository's Actions cache (kept from expiring by the scheduled update check).
- Every change to main is also published as an optimised (R8) build, a prerelease the in-app updater offers (`android-ci.yml`).
- New ivLyrics Android releases are watched by `ivlyrics-watch.yml`, which opens an issue labelled ivlyrics-update so their new code and features are brought in.
- New Spicy Lyrics Mobile releases are merged in by `tools/upstream_sync.sh`, run every six hours by `upstream-sync.yml`, which opens an issue when one needs a hand.

## Updates from Spicy Lyrics Mobile

- 2026-12-12: Spicy Lyrics Mobile 0.20.1 merged in, with every Plus change kept.
- 2026-11-15: Spicy Lyrics Mobile 0.20.0 merged in, with every Plus change kept.
- **Follow your Spotify account**: with a Spotify sign-in (Settings → Sources), the app shows what the account plays even when Spotify is not open on the phone, such as on another device, with play, pause, skip and seek.
