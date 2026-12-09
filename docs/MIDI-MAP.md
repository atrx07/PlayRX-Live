# USB MIDI behavior

## Chord input

Note On and Note Off update the held-note set. A Note On with velocity zero releases the note. Hold state is tracked per MIDI channel. Project settings can count notes on the full keyboard or below C4.

**Follow played chords** lets built-in bass, synth and pad parts use detected harmony on beat boundaries. A sample with a source key and **Follow MIDI chord root** enabled can transpose during a held gate or an active loop. Melodic lanes and explicitly key-labeled filenames default to following. Ordinary kit sounds keep their tuning. The chord label remains visible with either clock source.

## Clock and transport

**Follow USB MIDI clock** enables the following system messages.

| Message | PlayRX behavior |
|---|---|
| F8 Timing Clock | Estimate tempo at 24 pulses per quarter note. After Start or Song Position and Continue, follow the absolute song beat and bar. Timing clocks alone carry no downbeat marker. |
| FA Start | Start at bar 1 and launch armed loops and queued scenes on the downbeat. |
| FB Continue | Resume playback. |
| FC Stop | Pause playback so Continue can resume. |
| F2 Song Position Pointer | Seek using the transmitted sixteenth-note position. |

An expired clock falls back to the project BPM. For a device test, see [Yamaha PSR arranger setup](PSR-SX.md).
