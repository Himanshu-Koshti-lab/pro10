import cv2,sys,numpy as np,glob
src,pre,out,w=sys.argv[1],sys.argv[2],sys.argv[3],int(sys.argv[4])
names=["Anime","Pastel","NDFilter","AutoTone","MistGlow"]
f=lambda p,t:(lambda i:cv2.putText(cv2.resize(i,(w,int(i.shape[0]*w/i.shape[1])),interpolation=cv2.INTER_AREA),t,(8,22),0,.6,(255,255,255),2))(cv2.imread(p))
c=[f(src,"original")]+[f(f"{pre}_{n}.jpg",n) for n in names]
cv2.imwrite(out,np.vstack([np.hstack(c[i:i+3]) for i in (0,3)]))
