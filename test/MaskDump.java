package com.pro10.camera; import java.nio.*; import java.nio.file.*;
/** in.rgba(256) guide.rgba(n) -> ab floats : same steps as StillProcessor */
public class MaskDump { public static void main(String[] a) throws Exception {
 Segmenter s=new Segmenter(Files.newInputStream(Paths.get(a[0])),2); float[] m=new float[65536]; s.run(Files.readAllBytes(Paths.get(a[1])),m); s.close();
 byte[] g=Files.readAllBytes(Paths.get(a[2])); int n=(int)Math.sqrt(g.length/4);
 float[] I=new float[n*n],P=new float[n*n]; MaskMath.prepare(m,g,n,I,P);
 GuidedMask q=new GuidedMask(n); q.compute(I,P,MaskMath.radius(n),MaskMath.EPS);
 ByteBuffer b=ByteBuffer.allocate(q.ab.length*4).order(ByteOrder.LITTLE_ENDIAN); b.asFloatBuffer().put(q.ab); Files.write(Paths.get(a[3]),b.array()); System.out.println("coverage "+MaskMath.coverage(m)); }}
