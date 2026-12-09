# Yamaha PSR arranger setup

Connect the keyboard's **USB TO HOST** port to the Android device in USB host mode. Use **Menu → Connect MIDI** and check that the status shows the keyboard. Play a chord and confirm that its name appears in the console. The same workflow applies to the PSR-E463 and the PSR-SX target family.

## Harmony

Open **Projects → New project → Arranger Starter** and launch **Verse**. **Follow played chords** is enabled in that project. It voices built-in bass, synth and pad parts on the beat. Try C major, C minor, then G in the same section. The monitor should show all three chords and the synth should change its third when the chord changes quality. The last recognized harmony can continue between chords.

Use **Below C4** in Project settings when playing a lead with your right hand. A keyboard that sends its style notes over MIDI can contribute extra notes to the detected chord. Choose the keyboard's MIDI settings to send the note parts you want PlayRX to hear.

For an imported melody, confirm its **Source key** during assignment. Check **Follow MIDI chord root** in the pad setup or editor. It defaults on for melodic lanes and for filenames with a key such as “Bb Min” on any lane. With **Follow played chords** on, a sounding sample shifts to the played root and keeps its timing. A B-flat melody moves up two semitones over C. A C major to C minor change keeps the recorded melody at the same pitch. Leave the pad switch off for drum loops to keep their original tuning. **Follow project key** controls the tuning when there is no live chord.

## Clock

Enable keyboard clock output when the model and its MIDI configuration support it. Switch on **Follow USB MIDI clock** in PlayRX and verify that Project settings show the received BPM. Start the style and verify downbeat alignment before cueing **Chorus**. If the keyboard sends notes without clock, set the same BPM manually. PlayRX uses the project tempo when the clock goes quiet.

For a device test, record Verse → Chorus while playing C major → C minor → G. Listen to the take for early or late downbeats, stretch artifacts, and changes of stereo width. Keep the keyboard model, Android device and audio output route with the test result.
