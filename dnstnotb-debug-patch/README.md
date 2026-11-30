# dnstnotb debug patch

Adds an in-game debug display and fixes two mic bugs. Works on top of the CUDA jar (GPU DLL untouched).

    python apply_debug_patch.py dnstnotb-1_0_0-cuda.jar dnstnotb-1_0_0-cuda-debug.jar

Put the new jar in `mods/` (remove the old one).

## What you see in game
Action bar (above the hotbar), flips every 2 s:
  A:  MIC [||||:.......] 0.004/0.012 idle        live mic level | threshold marker ':' | state
  B:  small.en | dec 180ms | x0.08 | heard 3/1    model | last decode time | realtime factor | heard/empty
Chat: a startup block (model, language, mic device, flags) and one line per heard phrase:
  [dnstnotb] heard: "stone" | 1 block match | 180 ms (0.08x)

States: idle, HEARING, DECODING, NO MODEL, NO AUDIO, MIC STALLED, MIC FAILED.

## Settings: `<game dir>/dnstnotb-debug.properties` (created on first run, reloads live)
    hud=true         action bar on/off
    chat=true        chat lines on/off
    threshold=0.012  mic level that counts as speech

## Reading the display
- Bar never moves while you talk -> mic is silent/blocked (wrong device, muted, or another app has it).
- Bar moves but stays left of ':' -> too quiet; lower `threshold` (try 0.004).
- HEARING -> DECODING but "heard" stays 0 and "empty" rises -> audio reaches Whisper but it returns nothing.
- "x0.08" = decode time / audio length. Well under 1 on GPU; near or above 1 means it is not really on the GPU.
- GPU proof is in logs/latest.log: `whisper_backend_init: using CUDA backend`.

## Changes vs original
1. New debug display (TranscriberDebug) + extra log lines prefixed [debug].
2. MicStreamRecorder: if no mic matches the configured name it now keeps running on the default mic
   (before: opened the default mic and then quit). Also stops a 100% CPU spin when a device stalls.
3. ModelManager remembers the model name and logs whisper system info.
Phrase detection and block matching are unchanged.
