package com.pro10.camera;
import android.graphics.*; import java.awt.image.BufferedImage; import java.io.*; import javax.imageio.ImageIO; import java.util.function.*;
public class HudTest {
 static Look[] L=Look.all(); static StillRenderer r; static BufferedImage src; static Bitmap[] tiles=new Bitmap[Hud.TILES];
 static void scene(String f) throws Exception { src=GlTest.argb(ImageIO.read(new File(f))); int cw=src.getWidth(),ch=Math.min(src.getHeight(),cw*4/3); BufferedImage t=new BufferedImage(LiveView.TILE_W,LiveView.TILE_H,2); t.createGraphics().drawImage(src.getSubimage(0,(src.getHeight()-ch)/2,cw,ch).getScaledInstance(LiveView.TILE_W,LiveView.TILE_H,16),0,0,null); for(int i=0;i<Hud.TILES;i++){ Shot s=new Shot(); s.look=L[i]; tiles[i]=r.render(new Bitmap(GlTest.argb(t)),0,s);} }
 static BufferedImage shot(int w,int h,float d,int it,Consumer<Hud> f,float spotx,float spoty) { Hud u=new Hud(); u.looks=L; u.lensText=new String[]{".6","1","2","3","5","10"}; u.lens=1; u.info="22 mm lens   f/1.7   1/120   ISO 64"; System.arraycopy(tiles,0,u.tiles,0,Hud.TILES); f.accept(u); u.layout(w,h,d,it,0); 
  BufferedImage o=new BufferedImage(w,h,2); Shot s=new Shot(); s.look=L[u.look]; s.blur=u.blurNow; s.blurAmt=u.blurAmt; s.spotX=spotx; s.spotY=spoty; s.spotSet=true; if(u.message==null){ Bitmap b=r.render(new Bitmap(GlTest.argb(src)),0,s); o.createGraphics().drawImage(b.im,(int)u.finder.left,(int)u.finder.top,(int)u.finder.width(),(int)u.finder.height(),null);} 
  Canvas c=new Canvas(new Bitmap(o)); u.draw(c); if(c.depth()!=0) throw new RuntimeException("unbalanced save/restore "+c.depth()); System.out.println("finder "+u.finder+" tile0 "+u.tile[0]+" shutter "+u.shutter+" bottom "+(h-u.shutter.bottom)); return o; }
 /** args: three photos, output prefix */
 public static void main(String[] a) throws Exception { r=new StillRenderer(GlTest.sh,GlTest.seg(),PaintTest.painter()); r.side=0; float d=2.8125f;
  scene(a[0]); ImageIO.write(shot(1080,2340,d,96,u->{u.look=0;u.bannerA=1;u.thumb=tiles[1];},0,0),"png",new File(a[3]+"1.png"));
  scene(a[1]); ImageIO.write(shot(1080,2340,d,96,u->{u.look=2;u.expose=.62f;u.toast="Hold still";u.toastA=1;u.info="22 mm lens   f/1.7   1/50   ISO 50";u.pending=1;u.thumb=tiles[2];},0,0),"png",new File(a[3]+"2.png"));
  scene(a[2]); ImageIO.write(shot(1080,2340,d,96,u->{u.look=4;u.lens=3;u.panel=true;u.blurChoice=2;u.blurNow=1;u.blurAmt=.6f;u.info="67 mm lens   f/2.4   1/120   ISO 80";u.thumb=tiles[4];},.5f,.36f),"png",new File(a[3]+"3.png"));
  // the finished drawing over the finder, phone held sideways
  scene(a[0]); BufferedImage land=GlTest.turn(src,90); ImageIO.write(shot(1080,2340,d,96,u->{u.look=0;u.drawn=new Bitmap(land);u.drawnA=1;u.drawnDeg=90;u.iconDeg=-90;u.toast="Anime photo saved";u.toastA=1;u.thumb=tiles[0];},0,0),"png",new File(a[3]+"4.png"));
  System.exit(0); } }
