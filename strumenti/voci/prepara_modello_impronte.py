"""prepara_modello_impronte.py ingresso.onnx uscita.onnx

Aggiunge al modello WeSpeaker ResNet34-LM di sherpa-onnx (wespeaker_en_voxceleb_resnet34_LM.onnx) la sottrazione
della media nel tempo delle caratteristiche audio (CMN), come pyannote WeSpeakerResNet34. Pesi invariati.
Fonte: https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx
Uso: uv run --with onnx python strumenti/voci/prepara_modello_impronte.py originale.onnx app/src/main/assets/voci_impronte.onnx
"""
import sys
import onnx
from onnx import helper

m = onnx.load(sys.argv[1]); g = m.graph
inp = g.input[0].name  # "feats" [B, T, 80]
nuovo = "feats_originali"
for n in g.node:
    n.input[:] = [nuovo if i == inp else i for i in n.input]
media = helper.make_node("ReduceMean", [inp], ["media_tempo"], axes=[1], keepdims=1, name="argo_media_tempo")
sottrai = helper.make_node("Sub", [inp, "media_tempo"], [nuovo], name="argo_sottrai_media")
g.node.insert(0, sottrai); g.node.insert(0, media)
for p in m.metadata_props:
    if p.key == "comment":
        p.value = "Argo: sottrazione della media nel tempo (CMN) come pyannote WeSpeakerResNet34"
onnx.checker.check_model(m)
onnx.save(m, sys.argv[2])
print("ok", sys.argv[2])
