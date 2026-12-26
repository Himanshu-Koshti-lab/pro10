import cv2,sys,numpy as np
im=cv2.cvtColor(cv2.imread(sys.argv[1]),cv2.COLOR_BGR2RGB)
for n,p in((256,'/tmp/t/in.rgba'),(512,'/tmp/t/g.rgba')): 
    s=cv2.resize(im,(n,n),interpolation=cv2.INTER_AREA); np.dstack([s,np.full((n,n),255,np.uint8)]).tofile(p)
