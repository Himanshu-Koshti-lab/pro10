package com.pro10.camera;
import android.graphics.*; import android.opengl.*; import java.awt.image.BufferedImage; import java.awt.geom.*; import java.awt.*; import java.io.*; import java.nio.*; import java.nio.file.*; import javax.imageio.ImageIO;
public class GlTest {
 static Pipeline.Shaders sh=new Pipeline.Shaders(){ public String load(String n){ try{return new String(Files.readAllBytes(Paths.get("assets/gl/"+n)));}catch(IOException e){throw new RuntimeException(e);} } };
 static Segmenter seg() throws IOException { return new Segmenter(Files.newInputStream(Paths.get("assets/seg.bin")),2); }
 static BufferedImage argb(BufferedImage i){ BufferedImage o=new BufferedImage(i.getWidth(),i.getHeight(),2); Graphics2D g=o.createGraphics(); g.drawImage(i,0,0,null); return o; }
 /** clockwise */ static BufferedImage turn(BufferedImage i,int deg){ int w=i.getWidth(),h=i.getHeight(); boolean s=deg%180!=0; BufferedImage o=new BufferedImage(s?h:w,s?w:h,2); for(int y=0;y<h;y++)for(int x=0;x<w;x++){ int X=x,Y=y; if(deg==90){X=h-1-y;Y=x;} else if(deg==180){X=w-1-x;Y=h-1-y;} else if(deg==270){X=y;Y=w-1-x;} o.setRGB(X,Y,i.getRGB(x,y)); } return o; }
 static BufferedImage flipH(BufferedImage i){ BufferedImage o=new BufferedImage(i.getWidth(),i.getHeight(),2); Graphics2D g=o.createGraphics(); g.drawImage(i,i.getWidth(),0,-i.getWidth(),i.getHeight(),null); return o; }
 static void jpg(BufferedImage i,String f) throws IOException { BufferedImage o=new BufferedImage(i.getWidth(),i.getHeight(),1); o.createGraphics().drawImage(i,0,0,null); ImageIO.write(o,"jpg",new File(f)); }
 static double diff(BufferedImage a,BufferedImage b){ int w=300,h=400; BufferedImage x=new BufferedImage(w,h,1),y=new BufferedImage(w,h,1); x.createGraphics().drawImage(a.getScaledInstance(w,h,Image.SCALE_AREA_AVERAGING),0,0,null); y.createGraphics().drawImage(b.getScaledInstance(w,h,Image.SCALE_AREA_AVERAGING),0,0,null); double s=0; for(int j=0;j<h;j++)for(int i=0;i<w;i++){int p=x.getRGB(i,j),q=y.getRGB(i,j); s+=Math.abs((p>>8&255)-(q>>8&255));} return s/w/h; }
 public static void main(String[] a) throws Exception {
  BufferedImage up=argb(ImageIO.read(new File(a[0]))); int W=up.getWidth(),H=up.getHeight(); Look[] L=Look.all(); String out=a[1];
  StillRenderer r=new StillRenderer(sh,seg(),PaintTest.painter()); System.out.println("max texture "+r.maxSize()); r.side=96;
  // the same scene stored in each of the four sensor directions must come out identical and upright
  BufferedImage ref=null;
  for(int t:new int[]{0,90,180,270}){ Shot s=new Shot(); s.look=L[1]; s.blur=1; s.blurAmt=.6f; s.time=5; long n=System.nanoTime(); Bitmap b=r.render(new Bitmap(turn(up,(360-t)%360)),t,s); System.out.printf("still turn %d -> %dx%d nobody=%b %.0f ms",t,b.getWidth(),b.getHeight(),r.nobody,(System.nanoTime()-n)/1e6); if(ref==null) ref=b.im; System.out.printf("  diff to first %.2f%n",diff(ref,b.im)); if(t==90) jpg(b.im,out+"still90.jpg"); }
  // object blur: the touched spot must stay sharp whatever way the phone is held. Touch the face at display (.47,.27)
  for(int dev:new int[]{0,90,180,270}) for(boolean front:new boolean[]{false,true}) { Shot s=new Shot(); s.look=L[0]; s.blur=2; s.blurAmt=1; s.deviceDeg=dev; s.front=front; s.spotSet=true;
    // what the finder shows: scene seen by a phone turned dev clockwise = upright turned counter-clockwise by dev; front shows it mirrored
    float u=.30f,v=.27f; float mu=front?1-u:u; float[] d=null; for(float x=0;x<=1.0001f;x+=.01f)for(float y=0;y<=1.0001f;y+=.01f){float[] q=Rot.displayToUpright(x,y,dev); if(Math.abs(q[0]-mu)<.006&&Math.abs(q[1]-v)<.006) d=new float[]{x,y};} s.spotX=d[0]; s.spotY=d[1]; s.spotR=.12f;
    Bitmap b=r.render(new Bitmap(argb(up)),0,s); System.out.printf("spot dev %d front %b: touched display (%.2f,%.2f) sharp at upright (%.2f,%.2f) = %.1f, elsewhere %.1f%n",dev,front,d[0],d[1],u,v,detail(b.im,u,v),detail(b.im,.75f,.27f)); if(dev==90&&!front) jpg(b.im,out+"spot.jpg"); }
  // nobody in the picture
  { BufferedImage e=new BufferedImage(1200,1600,2); Graphics2D g=e.createGraphics(); g.setPaint(new GradientPaint(0,0,new java.awt.Color(120,160,210),0,1600,new java.awt.Color(70,90,60))); g.fillRect(0,0,1200,1600); Shot s=new Shot(); s.look=L[1]; s.blur=1; s.blurAmt=.6f; r.render(new Bitmap(e),0,s); System.out.println("empty scene nobody="+r.nobody); }
  // full 12 MP
  { BufferedImage big=new BufferedImage(4000,3000,2); big.createGraphics().drawImage(turn(up,270),0,0,4000,3000,null); Shot s=new Shot(); s.look=L[4]; s.blur=1; s.blurAmt=.6f; long n=System.nanoTime(); Bitmap b=r.render(new Bitmap(big),90,s); System.out.printf("12 MP -> %dx%d in %.1f s on the software GPU%n",b.getWidth(),b.getHeight(),(System.nanoTime()-n)/1e9); jpg(b.im,out+"12mp.jpg"); }
  // live preview, same context
  final Bitmap[] tiles=new Bitmap[L.length]; final int[] person={-9}; LiveView lv=new LiveView(new LiveView.Host(){ public void redraw(){} public void tile(int i,Bitmap b){tiles[i]=b;} public void person(int s){person[0]=s; System.out.println("  person state "+s);} public void glFailed(String w){throw new RuntimeException(w);} },L,sh,seg());
  lv.onSurfaceCreated(null,null); int vw=720,vh=960; int fb=Pipeline.target(vw,vh,false,false).fbo; android.opengl.Shim0.fb=fb;
  lv.setTestSize(vw,vh,1080,1440);
  for(int dev:new int[]{0,90}) { BufferedImage disp=dev==0?up:null; BufferedImage scene=up; if(dev==90){ // phone turned clockwise: upright photo is landscape; make a landscape scene with the person in it
      BufferedImage land=new BufferedImage(1440,1080,2); Graphics2D g=land.createGraphics(); g.setPaint(new java.awt.Color(60,90,120)); g.fillRect(0,0,1440,1080); for(int i=0;i<1440;i+=60){g.setPaint(new java.awt.Color(200,(i*7)%255,80));g.fillRect(i,0,30,1080);} g.drawImage(up,300,0,810,1080,null); scene=land; disp=turn(land,270); }
    lv.deviceDeg=dev; lv.look=L[1]; lv.blur=1; lv.blurAmt=.6f; int src=tex(disp); long n=0; for(int f=0;f<24;f++){ lv.pipe().copy(src,Pipeline.FLIP_Y,lv.fullTarget()); if(f==20)n=System.nanoTime(); lv.draw(); Thread.sleep(60);} Pipeline.check("live"); BufferedImage shot=read(fb,vw,vh,true); jpg(shot,out+"live"+dev+".jpg");
    // saved photo of the same moment must match what the preview showed
    Shot s=new Shot(); s.look=L[1]; s.blur=1; s.blurAmt=.6f; s.deviceDeg=dev; Bitmap b=r.render(new Bitmap(argb(scene)),0,s); System.out.printf("dev %d preview vs photo diff %.2f / 255%n",dev,diff(shot,turn(b.im,(360-dev)%360))); GLES20.glDeleteTextures(1,new int[]{src},0); }
  // every filter: the saved photo must match what the preview showed (Anime: with the simple drawing, PaintTest covers the model)
  r.side=0;
  lv.deviceDeg=0; int all=tex(up); boolean good=true; lv.look=L[Look.START]; lv.blur=0; for(int f=0;f<48;f++){ lv.pipe().copy(all,Pipeline.FLIP_Y,lv.fullTarget()); lv.draw(); }  // let Auto Tone settle on this scene
  for(Look l:L){ lv.look=l; lv.blur=0; for(int f=0;f<4;f++){ lv.pipe().copy(all,Pipeline.FLIP_Y,lv.fullTarget()); lv.draw(); } Shot s=new Shot(); s.look=l; double d=diff(read(fb,vw,vh,true),r.render(new Bitmap(argb(up)),0,s).im); good&=d<4; System.out.printf("%-10s preview vs photo diff %.2f / 255%n",l.name,d); } System.out.println(good?"ALL PASSED":"FAILED");
  BufferedImage sheet=new BufferedImage(LiveView.TILE_W*5,LiveView.TILE_H,2); for(int i=0;i<L.length;i++) sheet.createGraphics().drawImage(tiles[i].im,i*LiveView.TILE_W,0,null); ImageIO.write(sheet,"png",new File(out+"tiles.png"));
  System.exit(good?0:1);
 }
 static double detail(BufferedImage b,float u,float v){ int cx=(int)(u*b.getWidth()),cy=(int)(v*b.getHeight()),n=b.getWidth()/12; double s=0; int k=0; for(int y=cy-n;y<cy+n;y++)for(int x=cx-n;x<cx+n;x++){ if(x<1||y<1||x>=b.getWidth()-1||y>=b.getHeight()-1)continue; int p=b.getRGB(x,y)>>8&255; s+=Math.abs(2*p-(b.getRGB(x+1,y)>>8&255)-(b.getRGB(x-1,y)>>8&255)); k++; } return s/k; }
 static int tex(BufferedImage i){ int[] t=new int[1]; GLES20.glGenTextures(1,t,0); GLES20.glActiveTexture(0x84C0); GLES20.glBindTexture(0xDE1,t[0]); Pipeline.params(0xDE1,false); GLUtils.texImage2D(0xDE1,0,new Bitmap(i),0); return t[0]; }
 static BufferedImage read(int fb,int w,int h,boolean flip){ GLES20.glBindFramebuffer(0x8D40,fb); ByteBuffer b=ByteBuffer.allocateDirect(w*h*4); GLES20.glReadPixels(0,0,w,h,0x1908,0x1401,b); BufferedImage o=new BufferedImage(w,h,2); for(int y=0;y<h;y++)for(int x=0;x<w;x++){int r=b.get()&255,g=b.get()&255,l=b.get()&255;b.get();o.setRGB(x,flip?h-1-y:y,255<<24|r<<16|g<<8|l);} return o; }
}
