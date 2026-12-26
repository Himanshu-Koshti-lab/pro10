package com.pro10.camera;
import android.graphics.*; import java.awt.image.BufferedImage; import java.io.*; import javax.imageio.ImageIO; import java.util.function.*;
public class HudTest {
 static Look[] L=Look.all(); static StillRenderer r; static BufferedImage src; static Bitmap[] tiles=new Bitmap[10];
 static void scene(String f) throws Exception { src=GlTest.argb(ImageIO.read(new File(f))); int cw=src.getWidth(),ch=(int)(cw*136f/156); BufferedImage t=new BufferedImage(156,136,2); t.createGraphics().drawImage(src.getSubimage(0,(src.getHeight()-ch)/2,cw,ch).getScaledInstance(156,136,16),0,0,null); for(int i=0;i<10;i++){ Shot s=new Shot(); s.look=L[i]; tiles[i]=r.render(new Bitmap(GlTest.argb(t)),0,s);} }
 static BufferedImage shot(int w,int h,float d,int it,Consumer<Hud> f,float spotx,float spoty) { Hud u=new Hud(); u.looks=L; u.lensText=new String[]{".6","1","2","3","5","10"}; u.lens=1; u.info="22 mm lens   f/1.7   1/120   ISO 64"; System.arraycopy(tiles,0,u.tiles,0,10); f.accept(u); u.layout(w,h,d,it,0); 
  BufferedImage o=new BufferedImage(w,h,2); Shot s=new Shot(); s.look=L[u.look]; s.blur=u.blurNow; s.blurAmt=u.blurAmt; s.spotX=spotx; s.spotY=spoty; s.spotSet=true; if(u.message==null){ Bitmap b=r.render(new Bitmap(GlTest.argb(src)),0,s); o.createGraphics().drawImage(b.im,(int)u.finder.left,(int)u.finder.top,(int)u.finder.width(),(int)u.finder.height(),null);} 
  Canvas c=new Canvas(new Bitmap(o)); u.draw(c); if(c.depth()!=0) throw new RuntimeException("unbalanced save/restore "+c.depth()); System.out.println("finder "+u.finder+" tile0 "+u.tile[0]+" shutter "+u.shutter+" bottom "+(h-u.shutter.bottom)); return o; }
 public static void main(String[] a) throws Exception { r=new StillRenderer(GlTest.sh,GlTest.seg());
  scene("/tmp/t/cup.png"); float d=2.8125f;
  ImageIO.write(shot(1080,2340,d,96,u->{u.look=2;u.bannerA=1;u.thumb=tiles[4];},0,0),"png",new File("/tmp/t/h1.png"));
  ImageIO.write(shot(1080,2340,d,96,u->{u.look=7;u.lens=3;u.info="67 mm lens   f/2.4   1/120   ISO 80";u.focusA=1;u.focusState=1;u.focusX=.6f;u.focusY=.36f;u.thumb=tiles[2];},0,0),"png",new File("/tmp/t/h2.png"));
  ImageIO.write(shot(1080,2340,d,96,u->{u.look=8;u.panel=true;u.blurChoice=3;u.blurNow=2;u.blurAmt=.7f;u.focusA=1;u.focusState=1;u.focusX=.5f;u.focusY=.36f;u.thumb=tiles[7];},.5f,.36f),"png",new File("/tmp/t/h3.png"));
  System.exit(0); } }
