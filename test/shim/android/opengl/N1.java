package android.opengl; import java.lang.foreign.*;
public class N1 { public static String str(int k){ MemorySegment m=(MemorySegment)N.c("glGetString","pi",k); return m.reinterpret(256).getUtf8String(0); } }
