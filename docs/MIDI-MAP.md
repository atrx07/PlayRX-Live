# USB MIDI behavior

## Chord input

Note On and Note Off update the held-note set. A Note On with velocity zero releases the note. Hold state is tracked per MIDI channel. Project settings can count notes on the full keyboard or below C4.

**Follow played chords** lets built-in bass, synth and pad parts use detected harmony on beat boundaries. The chord label remains visible with either clock source.

## Clock and transport

**Follow USB MIDI clock** enables the following system messages.

| Message | PlayRX behavior |
|---|---|
| F8 Timing Clock | Estimate tempo at 24 pulses per quarter note. Use transport position for phase when it is available. |
| FA Start | Start playback at bar 1. |
| FB Continue | Resume playback. |
| FC Stop | Pause playback so Continue can resume. |
| F2 Song Position Pointer | Seek using the transmitted sixteenth-note position. |

An expired clock falls back to the project BPM. For a device test, see [Yamaha PSR arranger setup](PSR-SX.md).
