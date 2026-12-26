uniform sampler2D uSrc, uSoft, uBokeh;
uniform float uP[18];
uniform vec3 uBand[8];
uniform vec3 uShadow, uHigh, uMono, uGlow;
uniform float uSeed;
#define EV uP[0]
#define TEMP uP[1]
#define TINT uP[2]
#define CONTRAST uP[3]
#define HILITE uP[4]
#define SHADE uP[5]
#define WHITE uP[6]
#define BLACK uP[7]
#define FADE uP[8]
#define SAT uP[9]
#define VIB uP[10]
#define CLARITY uP[11]
#define SHARP uP[12]
#define GRAIN uP[13]
#define VIGN uP[14]
#define GLOW uP[15]
#define SKIN uP[16]
#define MONO uP[17]

float hash(ivec2 p){
  uint h = uint(p.x)*1664525u + uint(p.y)*1013904223u + uint(uSeed)*69069u;
  h ^= h>>16; h *= 0x7feb352du; h ^= h>>15; h *= 0x846ca68bu; h ^= h>>16;
  return float(h & 0xffffu)/65535.;
}
float noise(vec2 p){
  vec2 f = fract(p); ivec2 i = ivec2(floor(p)); f = f*f*(3.-2.*f);
  return mix(mix(hash(i),hash(i+ivec2(1,0)),f.x), mix(hash(i+ivec2(0,1)),hash(i+ivec2(1,1)),f.x), f.y) - .5;
}
vec3 hsv(vec3 c){
  float mx=max(c.r,max(c.g,c.b)), mn=min(c.r,min(c.g,c.b)), d=mx-mn, h=0.;
  if (d>1e-5){ if(mx==c.r) h=mod((c.g-c.b)/d,6.); else if(mx==c.g) h=(c.b-c.r)/d+2.; else h=(c.r-c.g)/d+4.; }
  return vec3(h*60., d/max(mx,1e-5), mx);
}
vec3 rgb(vec3 c){
  vec3 k = clamp(abs(mod(c.x/60.+vec3(0.,4.,2.),6.)-3.)-1.,0.,1.);
  return c.z*mix(vec3(1.),k,c.y);
}
vec3 band(float h){
  float e[9]; e[0]=0.;e[1]=30.;e[2]=60.;e[3]=120.;e[4]=180.;e[5]=225.;e[6]=270.;e[7]=315.;e[8]=360.;
  for (int i=0;i<8;i++) if (h < e[i+1]) {
    float t = smoothstep(0.,1.,(h-e[i])/(e[i+1]-e[i]));
    return mix(uBand[i], uBand[(i+1)%8], t);
  }
  return uBand[0];
}
void main(){
  float mn = min(uSize.x,uSize.y);
  vec2 px = (mn/1500.)/uSize;           // one detail step, same look at any resolution
  vec3 c = texture(uSrc, vUv).rgb;
  float L0 = luma(c), keep = 1.;

  if (SKIN > 0.) {
    vec3 h = hsv(c);
    float hw = h.x > 180. ? h.x-360. : h.x;
    float m = smoothstep(-12.,4.,hw)*(1.-smoothstep(38.,54.,hw))*smoothstep(.08,.18,h.y)*(1.-smoothstep(.62,.8,h.y))*smoothstep(.2,.4,h.z);
    if (m > .01) {
      vec3 s = c; float w = 1.;
      for (int i=0;i<16;i++){
        float a=float(i)*2.39996323, q=sqrt((float(i)+.5)/16.);
        vec3 t = texture(uSrc, vUv + vec2(cos(a),sin(a))*q*px*9.).rgb;
        float d = luma(t)-L0, k = exp(-d*d*260.);
        s += t*k; w += k;
      }
      c = mix(c, s/w, m*SKIN);
    }
  }
  float hp = L0 - .25*(luma(texture(uSrc,vUv+px*vec2(1,0)).rgb)+luma(texture(uSrc,vUv-px*vec2(1,0)).rgb)
                      +luma(texture(uSrc,vUv+px*vec2(0,1)).rgb)+luma(texture(uSrc,vUv-px*vec2(0,1)).rgb));
  if (uBlurMode > 0) {
    float k = coc(vUv, texture(uSrc, vUv).rgb);
    if (uBlurMode == 2) k = smoothstep(0.,.22,k);
    c = mix(c, texture(uBokeh, vUv).rgb, k);
    keep = 1.-k;
  }
  vec4 soft = texture(uSoft, vUv);
  vec3 wb = vec3(1.+.22*TEMP, 1.-.10*TINT, 1.-.26*TEMP);
  wb /= dot(wb, vec3(.299,.587,.114));
  float ev = exp2(EV);
  vec3 p = toPerc(toLin(c)*wb*ev);
  float B = min(1., toPerc(vec3(luma(toLin(soft.rgb))*ev)).r);
  if (MONO > 0.) p = mix(p, vec3(dot(p,uMono)), MONO);

  float L = min(luma(p),1.);
  float base = clamp(B, L-.10, L+.10);    // stay near the pixel's own tone across hard edges: no halos
  p *= exp2(.45*(SHADE*(1.-smoothstep(0.,.6,base)) + HILITE*smoothstep(.4,1.,base)));
  float dt = L-B;
  p += CLARITY*dt/(1.+30.*dt*dt)*4.*clamp(L*(1.-L),0.,.25);
  p += SHARP*hp*keep;
  p = clamp((p-BLACK)/(WHITE-BLACK),0.,1.);
  if (CONTRAST >= 0.) p = mix(p, p*p*(3.-2.*p), CONTRAST);
  else p = mix(p, .5+(p-.5)*.6, -CONTRAST);

  if (MONO < 1.) {
    vec3 h = hsv(p); L = luma(p);
    vec3 b = band(clamp(h.x,0.,359.99)) * smoothstep(.03,.22,h.y);
    float skin = 1.-.55*(1.-smoothstep(0.,26.,abs(h.x-24.)));
    float s = clamp(h.y*(1.+b.y), 0., 1.);
    s *= 1. + SAT + VIB*(1.-h.y)*skin;
    vec3 q = rgb(vec3(mod(h.x+b.x+360.,360.), clamp(s,0.,1.), h.z));
    q *= mix(1., (L+.02)/(luma(q)+.02), .8) * (1.+b.z*h.y);
    p = clamp(q,0.,1.);
  }
  L = luma(p);
  p += uShadow*(1.-L)*(1.-L)*smoothstep(0.,.12,L+.04) + uHigh*L*L*(1.6-L);
  p = p*(1.-FADE) + FADE*vec3(.92,.96,1.)*(1.-L*.35);
  p = 1.-(1.-clamp(p,0.,1.))*(1.-uGlow*GLOW*soft.a);

  vec2 v = (vUv-.5)*uSize/mn;
  p *= 1.-VIGN*smoothstep(.3,.95,length(v));
  if (GRAIN > 0.) {
    vec2 g = vUv*uSize/(mn/1500.);
    float n = noise(g*.75)*.75 + noise(g*.36+17.)*.5;
    L = luma(p);
    p += GRAIN*n*(.35+.65*4.*L*(1.-L));
  }
  p += (hash(ivec2(gl_FragCoord.xy))-.5)/255.;
  frag = vec4(clamp(p,0.,1.),1.);
}
