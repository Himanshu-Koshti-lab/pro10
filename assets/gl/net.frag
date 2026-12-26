// One layer of the drawing network. Four channels per slice of a texture array, up to four slices written at once.
// Defined by Painter: OUTS = slices written, and one of CONV, DEPTHWISE, NORM, STATS, FEED, SHOW
precision highp float;
precision highp int;
uniform mediump sampler2DArray uSrc;
layout(location=0) out highp vec4 o0;
#if OUTS > 1
layout(location=1) out highp vec4 o1;
#endif
#if OUTS > 2
layout(location=2) out highp vec4 o2;
#endif
#if OUTS > 3
layout(location=3) out highp vec4 o3;
#endif
#if OUTS == 1
#define EACH(f) f(0,o0,b0,r0)
#elif OUTS == 2
#define EACH(f) f(0,o0,b0,r0) f(1,o1,b1,r1)
#elif OUTS == 3
#define EACH(f) f(0,o0,b0,r0) f(1,o1,b1,r1) f(2,o2,b2,r2)
#else
#define EACH(f) f(0,o0,b0,r0) f(1,o1,b1,r1) f(2,o2,b2,r2) f(3,o3,b3,r3)
#endif
uniform ivec2 uN;           // size of the source, after doubling it when UP
uniform int uFirst;         // first slice written

#if defined(CONV) || defined(DEPTHWISE)
#ifdef CONSTANTS
#define SPAN ((K*K*INS*4+15)/16*16)
layout(std140) uniform Weights { mediump vec4 w[SPAN*OUTS]; };
#else
uniform mediump sampler2D uW;
#endif
uniform vec4 uScale[4], uBias[4];
ivec2 mirror(ivec2 q){ q = abs(q); return uN-1-abs(uN-1-q); }
#endif

#ifdef CONV
#define ZERO(i,o,b,r) o = vec4(0.);
#define PART(i,o,b,r) mediump vec4 b = vec4(0.);
#ifdef CONSTANTS
#define ROWS(i,o,b,r) int r = i*SPAN + (ky*K+kx)*INS*4;
#define TERM(i,o,b,r) b += w[r+x]*v.x + w[r+x+1]*v.y + w[r+x+2]*v.z + w[r+x+3]*v.w;
#define DONE(i,o,b,r) o += uBias[i];
#else
#define ROWS(i,o,b,r) int r = (uFirst+i)*K*K + ky*K + kx;
#define TERM(i,o,b,r) b += texelFetch(uW,ivec2(x,r),0)*v.x + texelFetch(uW,ivec2(x+1,r),0)*v.y + texelFetch(uW,ivec2(x+2,r),0)*v.z + texelFetch(uW,ivec2(x+3,r),0)*v.w;
#define DONE(i,o,b,r) o = o*uScale[i] + uBias[i];
#endif
#define SUM(i,o,b,r) o += b;
void main(){
  ivec2 p = ivec2(gl_FragCoord.xy)*STRIDE - PAD;
  EACH(ZERO)
  for (int ky=0;ky<K;ky++) for (int kx=0;kx<K;kx++) {
    ivec2 q = mirror(p+ivec2(kx,ky));
#ifdef UP
    vec2 uv = (vec2(q)+.5)/vec2(uN);
#endif
    EACH(PART)
    EACH(ROWS)
    for (int s=0;s<INS;s++) {
#ifdef UP
      mediump vec4 v = textureLod(uSrc, vec3(uv,float(s)), 0.);
#else
      mediump vec4 v = texelFetch(uSrc, ivec3(q,s), 0);
#endif
      int x = s*4;
      EACH(TERM)
    }
    EACH(SUM)
  }
  EACH(DONE)
#ifdef TANH
  o0 = tanh(o0);
#endif
}
#endif

#ifdef DEPTHWISE
#define ZERO(i,o,b,r) o = vec4(0.);
#define TERM(i,o,b,r) o += texelFetch(uW,ivec2(uFirst+i,ky*K+kx),0)*texelFetch(uSrc,ivec3(q,uFirst+i),0);
#define DONE(i,o,b,r) o = o*uScale[i] + uBias[i];
void main(){
  ivec2 p = ivec2(gl_FragCoord.xy) - PAD;
  EACH(ZERO)
  for (int ky=0;ky<K;ky++) for (int kx=0;kx<K;kx++) { ivec2 q = mirror(p+ivec2(kx,ky)); EACH(TERM) }
  EACH(DONE)
}
#endif

#ifdef STATS
// average and root mean square of an 8x8 block over all slices
uniform int uSlices;
void main(){
  ivec2 a = ivec2(gl_FragCoord.xy)*8, b = min(a+8, uN);
  float m = 0., q = 0.;
  for (int s=0;s<uSlices;s++) for (int y=a.y;y<b.y;y++) for (int x=a.x;x<b.x;x++) {
    vec4 v = texelFetch(uSrc, ivec3(x,y,s), 0);
    m += dot(v,vec4(1.)); q += dot(v,v);
  }
  float n = float((b.x-a.x)*(b.y-a.y)*uSlices*4);
  o0 = vec4(m/n, sqrt(q/n), 0., 1.);
}
#endif

#ifdef NORM
uniform highp float uMean, uInv;
uniform vec4 uGamma[4], uBeta[4];
#ifdef ADD
uniform mediump sampler2DArray uKept;
#define REST(i) + texelFetch(uKept, ivec3(p,uFirst+i), 0)
#else
#define REST(i)
#endif
#ifdef ACT
#define BEND(o) o = max(o, .2*o);
#else
#define BEND(o)
#endif
#define ONE(i,o,b,r) o = (texelFetch(uSrc, ivec3(p,uFirst+i), 0)-uMean)*uInv*uGamma[i] + uBeta[i] REST(i); BEND(o)
void main(){ ivec2 p = ivec2(gl_FragCoord.xy); EACH(ONE) }
#endif

#ifdef FEED
// the photo, scaled down evenly, as values from -1 to 1
uniform sampler2D uPhoto;
uniform float uLod;
void main(){
  vec3 c = vec3(0.);
  for (int y=0;y<4;y++) for (int x=0;x<4;x++) c += textureLod(uPhoto, (floor(gl_FragCoord.xy)+(vec2(x,y)+.5)*.25)/vec2(uN), uLod).rgb;
  o0 = vec4(c/8.-1., 0.);
}
#endif

#ifdef SHOW
void main(){ o0 = vec4(texelFetch(uSrc, ivec3(ivec2(gl_FragCoord.xy),0), 0).rgb*.5+.5, 1.); }
#endif
