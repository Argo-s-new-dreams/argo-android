"""confronta_con_pyannote.py pyannote_wespeaker.bin voci_impronte.onnx audio1.wav [audio2.wav …]

Impronta dello stesso audio calcolata come Argo desktop (pyannote, rete wespeaker-voxceleb-resnet34-LM) e come
Argo per Android (sherpa-onnx con voci_impronte.onnx), poi la tabella incrociata delle somiglianze.
Verdetto come per l'iPhone: ≥ 0,80 sullo stesso audio = compatibili.
Uso: uv run --with "pyannote.audio" --with sherpa-onnx --with soundfile python strumenti/voci/confronta_con_pyannote.py …
"""
import sys
import warnings
from pathlib import Path

warnings.filterwarnings("ignore")
import numpy as np
import sherpa_onnx
import soundfile as sf
import torch
import torchaudio.functional as F
from pyannote.audio import Model

modello_py, modello_onnx, file = sys.argv[1], sys.argv[2], sys.argv[3:]


def leggi(p):
    x, sr = sf.read(p, dtype="float32")
    x = x.mean(1) if x.ndim > 1 else x
    return F.resample(torch.from_numpy(x), sr, 16000).numpy() if sr != 16000 else x


m = Model.from_pretrained(modello_py); m.eval()
ex = sherpa_onnx.SpeakerEmbeddingExtractor(sherpa_onnx.SpeakerEmbeddingExtractorConfig(model=modello_onnx))


def pc(x):
    with torch.no_grad():
        return m(torch.from_numpy(x)[None, None]).numpy()[0]


def telefono(x):
    s = ex.create_stream(); s.accept_waveform(16000, x); s.input_finished()
    return np.array(ex.compute(s))


def cos(a, b):
    return float(a @ b / np.linalg.norm(a) / np.linalg.norm(b))


E = {}
for p in file:
    x = leggi(p); k = Path(p).stem[:10]
    E[k] = (pc(x), telefono(x))
    print(f"{k:>10}: stesso audio computer↔telefono = {cos(*E[k]):.3f}")
print("\nRiga = computer, colonna = telefono")
print(" " * 11 + " ".join(f"{k:>10}" for k in E))
for a in E:
    print(f"{a:>10} " + " ".join(f"{cos(E[a][0], E[b][1]):10.2f}" for b in E))
