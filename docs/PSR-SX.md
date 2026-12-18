# Yamaha PSR arranger setup

Connect the keyboard's **USB TO HOST** port to the Android device in USB host mode. Use **Menu → Connect MIDI** and check that the status shows the keyboard. Play a chord and confirm that its name appears in the console. The same workflow applies to the PSR-E463 and the PSR-SX target family.

## Harmony

Open **Projects → New project → Arranger Starter** and launch **Verse**. **Follow played chords** is enabled in that project. It voices built-in bass, synth and pad parts on the beat. Try C major, C minor, then G in the same section. The monitor should show all three chords and the synth should change its third when the chord changes quality. The last recognized harmony can continue between chords.

Use **Below C4** in Project settings when playing a lead with your right hand. A keyboard that sends its style notes over MIDI can contribute extra notes to the detected chord. Choose the keyboard's MIDI settings to send the note parts you want PlayRX to hear.

For an imported melody, confirm its **Source key** during assignment. Check **Follow MIDI chord root** in the pad setup or editor. It defaults on for melodic lanes and for filenames with a key such as “Bb Min” on any lane. With **Follow played chords** on, a sounding sample shifts to the played root and keeps its timing. A B-flat melody moves up two semitones over C. A C major to C minor change keeps the recorded melody at the same pitch. Leave the pad switch off for drum loops to keep their original tuning. **Follow project key** controls the tuning when there is no live chord.

## Clock

Enable keyboard clock output when the model and its MIDI configuration support it. Switch on **Follow USB MIDI clock** in PlayRX and verify that Project settings show the received BPM. Start the style and verify downbeat alignment before cueing **Chorus**. If the keyboard sends notes without clock, set the same BPM manually. PlayRX uses the project tempo when the clock goes quiet.

On a PSR-SX700, check **Transmit Clock** in the MIDI system settings ([Yamaha reference manual](https://data.yamaha.com/files/download/other_assets/7/1279207/psrsx900_en_rm_b0.pdf#page=122)). If the keyboard sends clock only during style playback, **Waiting for clock** while idle is expected. Start the style and look for **Following keyboard bars**. A BPM with **Waiting for keyboard transport** means PlayRX lacks a downbeat marker. Check Start/Stop transmission and restart the style with PlayRX already connected.

For a first-bar test, use a wired output and a tempo-synced drum loop with a known source BPM. Set the project tempo to match the keyboard for the first run. Start after several seconds of silence, then stop and restart quickly. Compare the initial attack, beats 2–4 and the next downbeat. Repeat after changing the keyboard tempo while stopped. The first attack is subject to the phone's output delay.

For a device test, record Verse → Chorus while playing C major → C minor → G. Listen to the take for early or late downbeats, stretch artifacts, and changes of stereo width. Keep the keyboard model, Android device and audio output route with the test result.

## Sync calibration

Use this for a steady timing difference between the keyboard's own percussion and PlayRX. An unpredictable first MIDI Start still depends on physical output latency. Calibration predicts subsequent beats. It does not correct clock drift, skipped audio, swing or silence at the start of a sample.

1. Connect the keyboard and select the audio output you'll use on stage. Enable **Follow USB MIDI clock**. Start a straight four-on-the-floor beat at 70–150 BPM with no fills or swing. Wait for **Following keyboard bars**.
2. Open **Sync calibration** from MIDI setup or the tempo settings. Check the output name and choose an input.
   - **USB return** needs both the keyboard rhythm and audio from the phone in the same USB recording. On the PSR-E463 see [function 056, Audio Loop Back](https://data.yamaha.com/files/download/other_assets/9/1170809/psre463_ew410_en_om_b0.pdf#page=69). Disable software input monitoring before enabling loopback to avoid feedback. Restore your previous loopback setting afterward.
   - **Phone mic** needs both sounds audible from the speaker. Set a comfortable volume, keep the phone near the speaker and avoid background noise. Some phones change outputs when the built-in mic opens. Calibration stops if Android changes the route.
3. End any recording and tap **Auto calibrate**. Grant recording permission when prompted. Both input methods use Android's recording permission. Audio is analyzed locally in memory and never saved, transmitted or played back by the calibration tool.
4. Keep playing for roughly 15–30 seconds. PlayRX temporarily solos its generated clicks on alternating beats. It compares each pair with the keyboard attack between them. A second pass checks the temporary correction before saving. The result reports the remaining difference and the number of agreeing hits. A weak signal, inconsistent tempo, missing input, cancellation or failed verification leaves the prior offset in place.
5. Check by ear with **Test click**. If PlayRX is late, use the minus button to advance it. If early, use plus. Adjustments take effect live and are saved per output, separately from projects. USB profiles use the model reported by Android so reconnecting to a different USB port keeps the setting. Two units reporting the same model and type share one profile.

For best results calibrate between songs. Turn off monitoring in any other recording software. If the USB mix differs from the sound at the speakers, check the result with the phone mic or use the manual controls. The manual controls and test click work without audio capture permission.
