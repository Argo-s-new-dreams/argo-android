# Componenti di terze parti

| Componente | Uso in Argo | Licenza | Fonte |
|---|---|---|---|
| NVIDIA Parakeet TDT 0.6B v3 | Modello di trascrizione di «Argo locale», scaricato sul telefono alla prima richiesta (versione int8 per sherpa-onnx, revisione `ed5d745`) | CC-BY-4.0 | [nvidia/parakeet-tdt-0.6b-v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3), [csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8](https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8) |
| sherpa-onnx 1.12.21 (con ONNX Runtime) | Motore di inferenza di Argo locale e VAD (`app/libs/sherpa-onnx-1.12.21.aar`) | Apache 2.0 (ONNX Runtime: MIT) | [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), AAR da [csukuangfj/sherpa-onnx-libs](https://huggingface.co/csukuangfj/sherpa-onnx-libs) |
| Silero VAD | Rilevamento del parlato (`app/src/main/assets/silero_vad.onnx`, dal pacchetto `silero-vad` 6.2.3) | MIT | [snakers4/silero-vad](https://github.com/snakers4/silero-vad) |
| Google ML Kit (GenAI Speech Recognition, Text Recognition) | Trascrizione Avanzata/Base e OCR delle foto | [Termini ML Kit](https://developers.google.com/ml-kit/terms) | Google Maven |
| Gemma 4 E2B (Google DeepMind), formato LiteRT-LM | Modello di Argo Live (laboratorio), scaricato sul telefono solo su richiesta (revisione `2e12bfd`, SHA-256 verificato) | Apache 2.0 | [google/gemma-4-E2B-it](https://huggingface.co/google/gemma-4-E2B-it), [litert-community/gemma-4-E2B-it-litert-lm](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| LiteRT-LM 0.20.0 (con LiteRT e Gson) | Motore di Gemma per Argo Live (`com.google.ai.edge.litertlm:litertlm-android`) | Apache 2.0 | [google-ai-edge/LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM), Google Maven |
| AndroidX, Jetpack Compose, CameraX, Kotlin, kotlinx | Interfaccia, fotocamera, coroutine, serializzazione | Apache 2.0 | Google Maven, Maven Central |

Attribuzione richiesta da CC-BY-4.0: *Parakeet TDT 0.6B v3* © NVIDIA, usato in versione quantizzata int8 senza altre modifiche. Licenza: https://creativecommons.org/licenses/by/4.0/. Il testo completo di tutte le licenze (Apache 2.0, MIT di ONNX Runtime e Silero VAD) è in [`app/src/main/assets/licenze_terze_parti.txt`](app/src/main/assets/licenze_terze_parti.txt) e nell'app in Impostazioni › Crediti › Licenze e riconoscimenti.

**Quando aggiungi una dipendenza o un modello:** aggiorna questa tabella e `licenze_terze_parti.txt`.
