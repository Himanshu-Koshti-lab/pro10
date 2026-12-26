import numpy as np,cv2,sys,flatbuffers,importlib
S=importlib.import_module('ai_edge_litert.schema_py_generated')
from ai_edge_litert.interpreter import Interpreter
b=bytearray(open('/home/claude/dl/mp/package/selfie_segmentation.tflite','rb').read())
m=S.ModelT.InitFromObj(S.Model.GetRootAsModel(b,0)); g=m.subgraphs[0]
tc=g.operators[-2]; feat=int(tc.inputs[0]); 
raw=S.Model.GetRootAsModel(b,0); 
hb=lambda i:np.frombuffer(bytes(m.buffers[g.tensors[i].buffer].data),'<f2').astype('f4')
# weights come through dequantize ops
src={int(o.outputs[0]):int(o.inputs[0]) for o in g.operators if len(o.inputs)==1}
w=hb(src[int(tc.inputs[1])]).reshape(2,2,16); bias=hb(src[int(tc.inputs[2])])[0]
g.operators=g.operators[:-2]; g.outputs=[feat]
fb=flatbuffers.Builder(1<<20); fb.Finish(m.Pack(fb),b'TFL3'); 
it=Interpreter(model_content=bytes(fb.Output())); it.allocate_tensors()
im=cv2.cvtColor(cv2.imread(sys.argv[1]),cv2.COLOR_BGR2RGB); s=cv2.resize(im,(256,256),interpolation=cv2.INTER_AREA)
np.dstack([s,np.full((256,256),255,np.uint8)]).tofile('/tmp/t/in.rgba')
it.set_tensor(it.get_input_details()[0]['index'],s[None].astype('f4')/255); it.invoke(); f=it.get_tensor(it.get_output_details()[0]['index'])[0]
o=np.zeros((256,256),'f4')
for i in range(2):
  for j in range(2): o[i::2,j::2]=f@w[i,j]+bias
ref=1/(1+np.exp(-o)); np.save('/tmp/t/ref.npy',ref); print('ref mean',ref.mean())
