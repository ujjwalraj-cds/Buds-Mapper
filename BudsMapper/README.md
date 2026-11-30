# Buds Mapper

Control what your earbud gestures do. Built for the OnePlus Nord Buds 3r, but it works with any earbuds that send standard media commands.

## What it does
- Listens for the media commands your buds send (play/pause, next, previous, play, pause, stop, headset hook).
- Lets you assign an action to each command:
  - Built in: Play/Pause, Next track, Previous track, Volume up, Volume down, Voice assistant, Game mode (Do Not Disturb), Mute/unmute, Flashlight, Do nothing
  - Custom: open any app, call a number, open a link (for example a WhatsApp link with a preset message)
- Commands with no assignment ("Default") are passed to your music app, so playback keeps working normally.

## What it cannot do
Settings stored inside the buds (noise control, equalizer, low-latency mode, firmware updates, per-bud battery, find my buds) use OnePlus's private protocol and need the official HeyMelody app. "Game mode" here is a phone-side Do Not Disturb toggle, not the buds' low-latency mode.

## Build the APK (Android Studio, on a PC)
1. Install Android Studio (free): https://developer.android.com/studio
2. Unzip this folder, then File > Open and choose the BudsMapper folder.
3. Let it sync (it downloads Gradle and the Android SDK). Accept any prompts.
4. Enable USB debugging on your phone, connect it, and press Run. Or Build > Build APK(s) and install the APK.

## First-time setup on the phone
1. Open the app and turn on the switch at the top (Listening). Allow notifications.
2. In the SETUP card: allow "Media control access" (needed so play/pause, next and previous reach your music app reliably; the app never reads your notifications; on Android 13+ a sideloaded app may need App info > three dots > "Allow restricted settings" first), allow "Display over other apps", set battery to Unrestricted, allow Do Not Disturb access (for game mode), and phone calls (only if you use call tasks).
3. In Settings > Bluetooth > your buds > earbud controls, set each gesture to a different action (for example double tap = next, triple tap = previous, long press = volume or another).
4. In the app, tap a command under BUTTON ACTIONS and pick its action. Long-press a row to test it.
5. Watch "Last command from your buds" to see which command each gesture sends.

## Notes
- You get only as many triggers as the buds can send as different commands.
- If gestures are ignored, close other music apps and toggle Listening off and on.

## License
Buds Mapper is free software, licensed under the GNU General Public License v3.0 or later. See [LICENSE](LICENSE).
