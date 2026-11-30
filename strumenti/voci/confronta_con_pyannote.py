import warnings; warnings.filterwarnings("ignore")
import numpy as np, soundfile as sf, torch, yaml, sherpa_onnx
from pyannote.audio.models.embedding import WeSpeakerResNet34
A="/home/claude/video-peppino-2/audio/"
file={"N 0_0":"0_0","N 1_0":"1_0","L 1_1":"1_1","L 1_3":"1_3","L 2_2":"2_2","P 1_2":"1_2","P 1_4":"1_4","B 2_1":"2_1"}
def leggi(n):
    x,sr=sf.read(A+n+".wav",dtype="float32")
    if x.ndim>1: x=x.mean(1)
    if sr!=16000:
        import torchaudio.functional as F
        x=F.resample(torch.from_numpy(x),sr,16000).numpy()
    return x
cfg=yaml.safe_load(open("config.yaml"))["model"]; cfg.pop("_target_")
from pyannote.audio import Model
m=Model.from_pretrained("/tmp/voci/pyannote_wespeaker.bin"); m.eval()
def py(x):
    with torch.no_grad(): return m(torch.from_numpy(x)[None,None]).numpy()[0]
c=sherpa_onnx.SpeakerEmbeddingExtractorConfig(model="emb_cmn.onnx",num_threads=2)
ex=sherpa_onnx.SpeakerEmbeddingExtractor(c)
def sh(x):
    s=ex.create_stream(); s.accept_waveform(16000,x); s.input_finished(); return np.array(ex.compute(s))
cos=lambda a,b: float(a@b/np.linalg.norm(a)/np.linalg.norm(b))
E={}
for k,n in file.items():
    x=leggi(n); E[k]=(py(x),sh(x)); print(f"{k}: {len(x)/16000:4.1f}s  stesso audio pyannote↔sherpa = {cos(*E[k]):.3f}")
print("\nIncrociato (riga pyannote come sul PC, colonna sherpa come su Android):")
ks=list(E); print(" "*7+" ".join(f"{k:>7}" for k in ks))
for a in ks: print(f"{a:>7}"+" ".join(f"{cos(E[a][0],E[b][1]):7.2f}" for b in ks))
