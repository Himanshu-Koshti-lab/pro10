package android.opengl;
import java.lang.foreign.*;
public class EGL14 { public static final int EGL_DEFAULT_DISPLAY=0; public static EGLContext EGL_NO_CONTEXT=new EGLContext(); static Object c(String n,String s,Object... a){return N.c(n,s,a);}
 public static EGLDisplay eglGetDisplay(int i){ MemorySegment f=(MemorySegment)c("eglGetPlatformDisplay","pipp",0x31DD,MemorySegment.NULL,MemorySegment.NULL); EGLDisplay d=new EGLDisplay(); d.p=f; return d; }
 static MemorySegment attr(long[] v){ MemorySegment m=N.A.allocate(8L*v.length,8); for(int i=0;i<v.length;i++) m.setAtIndex(ValueLayout.JAVA_LONG,i,v[i]); return m; }
 public static boolean eglInitialize(EGLDisplay d,int[] a,int ao,int[] b,int bo){ return (int)c("eglInitialize","ippp",d.p,MemorySegment.NULL,MemorySegment.NULL)==1; }
 public static boolean eglChooseConfig(EGLDisplay d,int[] at,int ao,EGLConfig[] cf,int co,int n,int[] nn,int no){ MemorySegment m=N.A.allocate(8,8),k=N.A.allocate(8,8); int r=(int)c("eglChooseConfig","ipppip",d.p,N.ints(at,ao),m,1,k); cf[co]=new EGLConfig(); cf[co].p=m.get(ValueLayout.ADDRESS,0); nn[no]=k.get(ValueLayout.JAVA_INT,0); return r==1; }
 public static EGLContext eglCreateContext(EGLDisplay d,EGLConfig f,EGLContext s,int[] a,int o){ EGLContext x=new EGLContext(); x.p=(MemorySegment)c("eglCreateContext","ppppp",d.p,f.p,MemorySegment.NULL,N.ints(a,o)); return x; }
 public static EGLSurface eglCreatePbufferSurface(EGLDisplay d,EGLConfig f,int[] a,int o){ EGLSurface x=new EGLSurface(); x.p=(MemorySegment)c("eglCreatePbufferSurface","pppp",d.p,f.p,N.ints(a,o)); return x; }
 public static boolean eglMakeCurrent(EGLDisplay d,EGLSurface a,EGLSurface b,EGLContext x){ return (int)c("eglMakeCurrent","ipppp",d.p,a.p,b.p,x.p)==1; } public static int eglGetError(){return (int)c("eglGetError","i");} }
