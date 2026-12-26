"""Convert MediaPipe selfie_segmentation.tflite (Apache-2.0) to a tiny flat format read by Segmenter.java."""
import tflite,sys,struct,numpy as np,collections
b=open(sys.argv[1],'rb').read()
m=tflite.Model.GetRootAsModel(b,0); g=m.Subgraphs(0)
N={v:k for k,v in vars(tflite.BuiltinOperator).items() if isinstance(v,int)}
def shape(i): 
    t=g.Tensors(i); return tuple(int(x) for x in t.ShapeAsNumpy())
def opt(o,cls):
    x=cls(); t=o.BuiltinOptions(); x.Init(t.Bytes,t.Pos); return x
alias={}; ops=[]
def half(i):
    i=alias.get(i,i); t=g.Tensors(i); return np.frombuffer(m.Buffers(t.Buffer()).DataAsNumpy().tobytes(),'<f2').reshape(shape(i))
for i in range(g.OperatorsLength()):
    o=g.Operators(i); oc=m.OperatorCodes(o.OpcodeIndex()); code=max(oc.BuiltinCode(),oc.DeprecatedBuiltinCode()); n=N[code]
    I=[int(x) for x in o.InputsAsNumpy()]; O=int(o.OutputsAsNumpy()[0])
    if n=='DEQUANTIZE': alias[O]=I[0]; continue
    d=dict(n=n,i=[I[0]],o=O,act=0,w=None,b=None,k=1,s=1)
    if n=='CONV_2D':
        p=opt(o,tflite.Conv2DOptions); w=half(I[1]); d.update(w=w,b=half(I[2]),k=w.shape[1],s=p.StrideW()); assert p.FusedActivationFunction()==0
        assert p.Padding()==0 or w.shape[1]==1
    elif n=='DEPTHWISE_CONV_2D':
        p=opt(o,tflite.DepthwiseConv2DOptions); w=half(I[1]); d.update(w=w,b=half(I[2]),k=w.shape[1],s=p.StrideW()); assert p.FusedActivationFunction()==0 and p.Padding()==0 and p.DepthMultiplier()==1
    elif n=='CUSTOM': w=half(I[1]); d.update(w=w,b=half(I[2]),k=2,s=2)
    elif n in('ADD','MUL'): d['i']=[I[0],I[1]]
    elif n=='RESIZE_BILINEAR':
        p=opt(o,tflite.ResizeBilinearOptions); print('resize align',p.AlignCorners(),'half',p.HalfPixelCenters()); d['k']=1 if p.HalfPixelCenters() else (2 if p.AlignCorners() else 0)
    elif n=='AVERAGE_POOL_2D':
        s=shape(I[0]); assert shape(O)[1]==1
    ops.append(d)
uses=collections.Counter(x for d in ops for x in d['i'])
ACT={'RELU':1,'HARD_SWISH':2,'LOGISTIC':3}
out=[]
for d in ops:
    if d['n'] in ACT:
        p=out[-1] if out else None
        q=next((q for q in reversed(out) if q['o']==d['i'][0]),None)
        if q is not None and uses[d['i'][0]]==1 and q['act']==0 and q['w'] is not None:
            q['act']=ACT[d['n']]; q['o']=d['o']; continue
        d['act']=ACT[d['n']]; d['n']='ACT'
    out.append(d)
ops=out
# greedy slot allocation from liveness
last={}
for t,d in enumerate(ops):
    for x in d['i']: last[x]=t
size=lambda i:int(np.prod(shape(i)))
inp=int(g.InputsAsNumpy()[0]); final=ops[-1]['o']; last[final]=10**9
slot={inp:0}; cap=[size(inp)]; free=[]
for t,d in enumerate(ops):
    need=size(d['o']); c=[s for s in free if cap[s]>=need and cap[s]<=need*2]
    if c: s=min(c,key=lambda s:cap[s]); free.remove(s)
    else: s=len(cap); cap.append(need)
    slot[d['o']]=s
    for x in set(d['i']):
        if last[x]==t: free.append(slot[x])
K={'CONV_2D':1,'DEPTHWISE_CONV_2D':2,'AVERAGE_POOL_2D':3,'MUL':4,'ADD':5,'RESIZE_BILINEAR':6,'CUSTOM':7,'ACT':8}
f=open(sys.argv[2],'wb'); W=lambda *a:f.write(struct.pack('>%di'%len(a),*a))
W(0x53454731,len(cap),*cap); W(len(ops))
for d in ops:
    si=shape(d['i'][0]); so=shape(d['o']); i2=slot[d['i'][1]] if len(d['i'])>1 else -1
    if d['n']=='MUL': assert shape(d['i'][1])[1]==1
    W(K[d['n']],slot[d['i'][0]],i2,slot[d['o']],si[3],si[1],so[3],so[1],d['k'],d['s'],d['act'])
    if d['w'] is not None:
        w=d['w'].astype('>f2'); bb=d['b'].astype('>f2'); W(w.size,bb.size); f.write(w.tobytes()); f.write(bb.tobytes())
f.close(); print(len(ops),'ops',len(cap),'slots',sum(cap)*4/1e6,'MB')
