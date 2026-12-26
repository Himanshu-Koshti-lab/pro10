package android.opengl;
import java.lang.foreign.*; import java.lang.invoke.*; import java.util.*;
final class N { static final Arena A=Arena.global(); static final Linker L=Linker.nativeLinker(); static final SymbolLookup G=SymbolLookup.libraryLookup(System.getProperty("gles"),A), E=SymbolLookup.libraryLookup(System.getProperty("egl"),A);
 static final Map<String,MethodHandle> M=new HashMap<>();
 // sig: ret + args: i int, f float, p pointer, v void
 static Object c(String name,String sig,Object... a){ try { MethodHandle h=M.get(name); if(h==null){ MemorySegment s=G.find(name).or(()->E.find(name)).orElseThrow(()->new RuntimeException("no "+name)); MemoryLayout[] l=new MemoryLayout[sig.length()-1]; for(int i=1;i<sig.length();i++) l[i-1]=lay(sig.charAt(i)); FunctionDescriptor d=sig.charAt(0)=='v'?FunctionDescriptor.ofVoid(l):FunctionDescriptor.of(lay(sig.charAt(0)),l); h=L.downcallHandle(s,d); M.put(name,h);} return h.invokeWithArguments(a);} catch(Throwable t){ throw new RuntimeException(name,t);} }
 static MemoryLayout lay(char c){ return c=='i'?ValueLayout.JAVA_INT:c=='f'?ValueLayout.JAVA_FLOAT:ValueLayout.ADDRESS; }
 static MemorySegment ints(int[] v,int o){ MemorySegment m=A.allocate(4L*(v.length-o)+4,8); for(int i=o;i<v.length;i++) m.setAtIndex(ValueLayout.JAVA_INT,i-o,v[i]); return m; }
 static void back(MemorySegment m,int[] v,int o){ for(int i=o;i<v.length;i++) v[i]=m.getAtIndex(ValueLayout.JAVA_INT,i-o); }
 static MemorySegment fl(float[] v,int o){ MemorySegment m=A.allocate(4L*(v.length-o)+4,8); for(int i=o;i<v.length;i++) m.setAtIndex(ValueLayout.JAVA_FLOAT,i-o,v[i]); return m; }
 static MemorySegment str(String s){ return A.allocateUtf8String(s); }
 static MemorySegment buf(java.nio.Buffer b){ if(b==null) return MemorySegment.NULL; if(!b.isDirect()) throw new RuntimeException("buffer must be direct"); return MemorySegment.ofBuffer(b); }
}
