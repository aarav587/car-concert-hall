# Car Concert Hall (Android)

Adds a concert hall effect, bass, treble and spaciousness to Spotify and other music apps on Android 9 or newer.

## How it works
1. `EffectService.java` runs in the background. Spotify announces "I'm playing, my audio session is #1234".
2. The service catches that announcement and attaches Android's built-in effects to that session (`HallEffects.java`):
   - Equalizer: bass (below 250 Hz) and treble (above 3 kHz)
   - EnvironmentalReverb: the hall (reverb time 1.0 s club, 2.2 s concert hall, 3.8 s stadium)
   - Virtualizer: spaciousness
3. `MainActivity.java` is the screen. Moving a slider saves the setting (`Settings.java`) and re-applies it.

## Build
Open this folder in Android Studio, connect your phone with USB debugging on, and press Run.
