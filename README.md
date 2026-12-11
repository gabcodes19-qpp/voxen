# Voxen

**Offline voice cloning on your phone.** Record 10 seconds of your voice, attach
any mp3, and Voxen makes it sound like you — entirely on-device, no account, no
cloud, no telemetry.

## How it works

1. **Record 10 s** of your voice (or import an audio clip) → that becomes a
   *voice profile*.
2. **Attach any audio** — mp3, m4a, wav (up to 10 minutes).
3. **Convert** — Voxen re-voices the audio with your profile and plays the
   original and the result side by side (A/B). Save to Music or share anywhere.

## Two engines (switchable)

| Engine | How it works | Output | License |
|---|---|---|---|
| **kNN-VC** | WavLM-Large layer-6 features + k-nearest-neighbour match against your voice bank + HiFi-GAN vocoder | 16 kHz | MIT |
| **OpenVoice v2** | Tone-color transfer: reference encoder + VITS-style converter with embedded vocoder | 22.05 kHz | MIT |

Both run on ONNX Runtime (CPU, 4 threads). The INT8 models are the default
(~10× smaller); FP32 is available in Settings for maximum quality. Models
download once from this repo's [models release](https://github.com/gabcodes19-qpp/voxen/releases/tag/models-v1)
and run fully offline afterwards.

## Building

```
./gradlew :app:assembleRelease
```

Release signing is injected by CI through `VOXEN_KEYSTORE*` env vars
(keystore lives only in Actions secrets — never in git). Tag `v*` publishes a
signed APK to a GitHub release; the app checks that feed for updates.

## Credits

- [kNN-VC](https://github.com/bshall/knn-vc) (Baas et al., Interspeech 2023, MIT)
- [OpenVoice](https://github.com/myshell-ai/OpenVoice) (myshell-ai, MIT)
- ONNX exports and pipeline reference: [voiceclonnx](https://github.com/TigreGotico/voiceclonnx) (Apache-2.0)
- [ONNX Runtime](https://onnxruntime.ai/) (MIT)

Dev · Gab
