package com.pro10.camera;
import java.nio.file.*; import java.nio.*;
public class SegTest { public static void main(String[] a) throws Exception {
  Segmenter s=new Segmenter(Files.newInputStream(Paths.get(a[0])),Integer.parseInt(a[3]));
  byte[] in=Files.readAllBytes(Paths.get(a[1])); float[] out=new float[65536];
  for(int i=0;i<40;i++){ long t=System.nanoTime(); s.run(in,out); if(i%10==9) System.out.printf("%.1f ms%n",(System.nanoTime()-t)/1e6);}
  ByteBuffer b=ByteBuffer.allocate(65536*4).order(ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(out); Files.write(Paths.get(a[2]),b.array());
  s.close(); }}
