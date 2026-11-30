import onnx
from onnx import helper, TensorProto
m=onnx.load("emb.onnx"); g=m.graph
inp=g.input[0].name  # "feats"
nuovo="feats_originali"
for n in g.node:
    n.input[:]=[nuovo if i==inp else i for i in n.input]
op=max(o.version for o in m.opset_import if o.domain in ("","ai.onnx"))
if op>=18:
    ax=helper.make_tensor("asse_tempo",TensorProto.INT64,[1],[1]); g.initializer.append(ax)
    rm=helper.make_node("ReduceMean",[inp,"asse_tempo"],["media_tempo"],keepdims=1)
else:
    rm=helper.make_node("ReduceMean",[inp],["media_tempo"],axes=[1],keepdims=1,name="argo_media_tempo")
sub=helper.make_node("Sub",[inp,"media_tempo"],[nuovo],name="argo_sottrai_media")
g.node.insert(0,sub); g.node.insert(0,rm)
p={x.key:x for x in m.metadata_props}
p["comment"].value="Argo: sottrazione della media nel tempo (CMN) come pyannote WeSpeakerResNet34"
onnx.checker.check_model(m); onnx.save(m,"emb_cmn.onnx"); print("opset",op,"ok")
