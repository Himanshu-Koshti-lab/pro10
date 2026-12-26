package com.pro10.camera;
import android.opengl.*; import java.awt.image.BufferedImage; import java.awt.*; import java.io.*; import java.nio.file.*; import javax.imageio.ImageIO;
/** in.png expected.png [out.png]: the drawing network must give what the original PyTorch model gave for the same picture. */
public class PaintTest {
 static Painter painter() { return new Painter(new Painter.Source(){ public InputStream open() throws IOException { return Files.newInputStream(Paths.get("assets/draw.bin")); } }, GlTest.sh); }
 public static void main(String[] a) throws Exception {
  BufferedImage in=ImageIO.read(new File(a[0])), ref=ImageIO.read(new File(a[1])); int w=in.getWidth(),h=in.getHeight();
  new StillRenderer(GlTest.sh,GlTest.seg(),PaintTest.painter()).maxSize();   // makes the GL context
  System.out.println(N1.str(0x1F01));
  BufferedImage big=new BufferedImage(w*4,h*4,2); big.createGraphics().drawImage(in,0,0,w*4,h*4,null);   // whole pixels, so scaling down again changes nothing
  int raw=GlTest.tex(big); Pipeline.Target t=Pipeline.target(w*4,h*4,false,true); new Pipeline(GlTest.sh).copy(raw,Pipeline.ID,t); Pipeline.mipmap(t.tex);
  Painter p=painter(); p.limitMs=150000; boolean ok=true;
  for(int run=0;run<2;run++){ p.constants=run==0;  long n=System.nanoTime(); Pipeline.Target o=p.paint(t.tex,w*4,h*4,Math.min(w,h)); GLES30.glFinish(); double ms=(System.nanoTime()-n)/1e6;
   BufferedImage b=GlTest.read(o.fbo,w,h,false); Pipeline.free(o); double sum=0; int max=0; int[] hist=new int[256]; for(int y=0;y<h;y++)for(int x=0;x<w;x++)for(int c=0;c<24;c+=8){ int d=Math.abs((b.getRGB(x,y)>>c&255)-(ref.getRGB(x,y)>>c&255)); sum+=d; hist[d]++; max=Math.max(max,d); }
   int left=(int)(w*h*3*.01),p99=255; while((left-=hist[p99])>0) p99--; double mean=sum/w/h/3; ok&=mean<1.2&&p99<9; System.out.printf("weights as %s: %dx%d in %.0f ms, difference to the original model: mean %.2f, 99%% below %d, largest %d of 255%n",run==0?"constants":"textures",w,h,ms,mean,p99+1,max); if(a.length>2) ImageIO.write(b,"png",new File(a[2])); }
  // running out of time must leave GL usable
  p.limitMs=0; try{ p.paint(t.tex,w*4,h*4,Math.min(w,h)); ok=false; System.out.println("no time limit"); }catch(RuntimeException e){ System.out.println("stops: "+e.getMessage()); } int e=GLES30.glGetError(); ok&=e==0;
  System.out.println(ok?"ALL PASSED":"FAILED"); System.exit(ok?0:1); }
}
