# PlayRX Live

[![Android Build](https://github.com/atrx07/PlayRX-Live/actions/workflows/android.yml/badge.svg)](https://github.com/atrx07/PlayRX-Live/actions/workflows/android.yml)

An open-source, free Android beat-making and live-performance app — inspired by pad/loop apps like Remixlive, but with **no paywall, no locked packs, and no locked features**.

PlayRX Live is built to work **in parallel with a Yamaha PSR-SX arranger keyboard** (SX600 / SX700 / SX900): the keyboard keeps doing its own backing/styles and lead playing, while the app adds synced loops, pads, and chord-aware accompaniment on the phone/tablet.

## Play the starter projects

1. Tap **Play demo** on first launch or choose **Menu → Projects → New project → Night Drive**. **Night Drive** starts on Groove at 100 BPM in G minor. Switch between Intro, Groove and Break, or open SONG for the eight-bar arrangement. The five bundled stereo loops are an original PlayRX composition with synthesized percussion, a plucked lead and a sustained pad, released with the project under its MIT license. For the generated accompaniment, choose **Arranger Starter** from the same list. Tap **Verse** in LOOP to start. Tap **Chorus** while it plays to cue the change for the next bar. The generated kit works with touch alone.
2. To play with a Yamaha keyboard, connect USB TO HOST through your Android device's USB adapter, then choose **Menu → Connect MIDI**. The chord label shows what the app hears. **Follow played chords** (in MIDI setup or under the circular BPM button) voices the built-in parts and shifts imported melodic samples to the played root. Confirm the sample’s source key during assignment. Choose **Below C4** if you play a lead with your right hand.
3. Switch on **Follow USB MIDI clock** if the keyboard is sending clock. Look for the received BPM in Project settings. When the clock goes quiet, PlayRX uses the project tempo. Chord following works with either clock source.
4. Choose **Rec → Master audio · WAV**, play a section change, and choose **Stop and save WAV**. The live stereo take offers playback and sharing. In SONG, **Export mix** and **Export stems** bounce the arrangement at its saved tempo.

Use **Menu → Scenes** to capture a sequence and the currently playing loops as a named scene. SEQ patterns can hold up to eight bars. **Cue** beside a saved project loads its samples before switching at the next bar, and the master recording carries across the switch. Imported audio retains stereo and can optionally follow the project key.

## Calibrate the keyboard clock

If the BPM is steady but PlayRX sounds consistently early or late, open **MIDI setup → Sync calibration** or tap the tempo button and choose **Sync calibration**. Set **Follow USB MIDI clock** first. Start a simple, straight keyboard rhythm with a kick on every beat at 70–150 BPM. Wait for **Following keyboard bars**.

Choose **USB return** for a keyboard that sends its own performance and PlayRX back over USB. On a PSR-E463, check **Audio Loop Back** (function 056). Disable input monitoring in other apps to prevent feedback. **Phone mic** is an alternative when listening through a speaker.

Tap **Auto calibrate** and allow audio capture. Keep the rhythm steady for both passes. PlayRX temporarily plays only test clicks, then saves the correction if the second measurement confirms it. Use **Test click**, the slider or the 1 ms buttons to fine-tune by ear. Negative values advance PlayRX. **Reset** clears the correction for this output. See [keyboard setup](docs/PSR-SX.md#sync-calibration) for routing and troubleshooting.

## Organize samples

Open **Samples → ⋮ → New folder**. Tap the folder, then choose **⋮ → Import samples** and select one or more audio files in the Android picker. The batch goes into the folder you started from. Use the play icon to audition a file or tap its name to review the BPM and key and assign it to the selected pad. Search looks across the whole library.

Long-press an item or choose **⋮ → Select** for a group. Choose **Copy** or **Cut**, navigate using the folder path, then tap **Paste here**. Copying a folder duplicates its audio and uses extra storage. Moving and renaming preserve pad links. Deleting from PlayRX can leave samples missing in saved projects. Your original files stay on your device.

## Read the pads and counters

Blank projects label each column by color, then number its rows from 1 to 6. The columns are R (red), O (orange), Y (yellow), G (green), C (cyan), P (pink), V (violet) and B (blue). Open **Edit**, select a pad and tap the pencil beside its name. Apply an empty name to restore its default. Saving the project keeps these labels, including on pads with no imported sample. Existing projects and the two starter sets retain their instrument names.

A playing pad's ring follows its own sample, including its trim and time stretch. The number counts beats within that sample. **LOOP** tracks the longest active loop, **SEQ** follows the selected pattern, **DRUM** counts the four beats of the bar and **SONG** counts bars through the arrangement. Without an active loop, **LOOP** follows the bar.

### Time a loop swap

For imported loops, set both pads to **Bar** under **Edit → Playback → Quantize**. Close Edit. With playback running, tap the outgoing pad and the incoming pad before the same downbeat. The outgoing loop keeps playing with a flashing red stop square. The incoming loop shows an amber cue. Tap either pad again before the downbeat to cancel its request.

**Beat** makes the change on the next beat and **Off** makes it immediately. Built-in loops use **Bar**. The first loop starts immediately when the transport is stopped. The main **Stop** button silences the set and clears the queue. With MIDI clock follow enabled, keyboard Stop pauses transport immediately and completes queued stops. Continue resumes the remaining loops.

## Edit a pad

Open **Edit** with the pencil on the tool rail. On a wide landscape screen, tap pads in **Select** mode to move between them without triggering sounds. Tap **Select** to switch to **Play** for live triggering. On any screen, tap the pad name to choose another pad. The editor stays on the same tab.

- **Waveform** lets you drag the edges to trim a sample, set fades, replace it or unload it. **Expand** gives you a larger waveform. **Preview** plays the edited sound once without launching a loop.
- **Playback** sets Loop, One-shot or Gate. Choose the start and stop timing for loops or the repeat count for other modes. Time stretch, reverse, grid cutting and bar fitting live here.
- **Sound** has gain, pan, transpose and the low-pass filter. Pad level, mute and solo work on built-in sounds too. Double-tap a slider to reset it.
- **Harmony** shows the source key, MIDI chord, total pitch shift and output key. A held chord is the last recognized chord after you release the keys. Enable **Follow MIDI** for the pad and global chord following to track the keyboard. Detect or correct the source key and BPM here. Those two values apply to all pads using that sample.

## Decisions (locked 2026-10-31)

- **License:** MIT — chosen for maximum open-source contribution. Anyone can use, fork, and contribute, including commercially, as long as the license notice stays.
- **MIDI first:** USB MIDI now, via the keyboard's USB TO HOST port. Bluetooth MIDI later (v2). This is deliberate: the SX600 has no 5-pin MIDI DIN ports, so USB TO HOST is the one connection that works across the whole SX family.
- **Parallel backing:** The keyboard supplies its own styles. PlayRX can add synchronized loops and generated accompaniment based on the chords you play.
- **All features free:** No premium tier. Sample packs in this repo must be CC0 or otherwise clearly licensed — never copied from a commercial app.

## Get the APK (no Android Studio needed)

Every push to `main` runs the **Android Build** GitHub Action, which builds a debug APK and uploads it as an artifact:

1. Open the repo on GitHub → **Actions** tab → latest successful **Android Build** run.
2. Scroll to **Artifacts** → download **PlayRX-Live-debug** (a zip containing `app-debug.apk`).
3. On your test Android phone, open the APK and allow "Install unknown apps" for your browser/files app when asked.
4. Connect a PSR-SX keyboard with a USB OTG cable to the phone/tablet's USB port, then choose **Menu → Connect MIDI**. Android will ask for USB permission — allow it.

## Quick start (Android Studio)

1. Open this folder in Android Studio (Hedgehog or newer).
2. Connect an Android device (Android 8.0+ recommended for low-latency audio).
3. Run the `app` configuration.
4. Connect a PSR-SX keyboard as above.

## Project layout

```
app/src/main/java/com/playrx/live/
  MainActivity.kt        # Compose pad grid, transport, chord display
  midi/
    MidiEngine.kt        # USB MIDI device open / note on-off / CC
    ChordDetector.kt     # Pure-Kotlin chord detection (no Android deps)
  audio/
    AudioEngine.kt       # Stereo mixer, transport and live scene scheduling
docs/
  PSR-SX.md              # How the SX family connects, and parallel-backing rules
  MIDI-MAP.md            # Transport, chord, and control mappings
  ROADMAP.md             # Phases 1-4
```

## Contributing

See `CONTRIBUTING.md`. Issues and PRs welcome — especially PSR-SX hardware test reports (model, cable, Android device, latency you felt).

## License

MIT. See `LICENSE`.
