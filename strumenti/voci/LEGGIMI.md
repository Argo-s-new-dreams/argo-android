# Voci sul telefono · modelli e verifica

Android divide le voci e calcola le impronte con sherpa-onnx, usando due modelli inclusi negli asset:

| File | Origine | Licenza |
|---|---|---|
| `voci_segmentazione.onnx` | pyannote segmentation 3.0, versione ONNX di k2-fsa (`sherpa-onnx-pyannote-segmentation-3-0/model.onnx`) | MIT |
| `voci_impronte.onnx` | WeSpeaker ResNet34-LM di sherpa-onnx + sottrazione della media nel tempo (`prepara_modello_impronte.py`) | CC BY 4.0 |

## Perché il modello è modificato
La rete è la stessa di pyannote community-1 (Argo desktop): con le stesse caratteristiche audio dà la stessa
impronta (somiglianza 1,0). sherpa-onnx però non sottrae la media nel tempo delle caratteristiche, pyannote sì:
senza correzione la somiglianza sullo stesso audio è 0,1-0,3. Con la sottrazione inserita in testa al modello:
0,80-0,89 (resta la differenza di finestra di analisi), sopra la soglia 0,80 usata per l'iPhone. Le voci
diverse restano sotto 0,2. La mezza precisione (fp16) non funziona con sherpa-onnx: il modello resta fp32.

## Verifica con voci vere (sul Mac)
Due o tre audio di una sola persona ciascuno, 20-30 secondi, con il consenso delle persone:

```
cd ~/Sviluppo/argo-android
uv run --with "pyannote.audio" --with sherpa-onnx --with soundfile python strumenti/voci/confronta_con_pyannote.py ~/.cache/torch/pyannote/models--pyannote--wespeaker-voxceleb-resnet34-LM/snapshots/*/pytorch_model.bin app/src/main/assets/voci_impronte.onnx ~/Desktop/io_1.wav ~/Desktop/io_2.wav ~/Desktop/altro.wav
```
