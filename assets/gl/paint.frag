// flat paint: every pixel takes the calmest of the eight brush sectors around it, stretched along the edges
uniform sampler2D uSrc, uTensor;
uniform vec2 uStep;       // one step, the same share of the picture at any resolution
uniform float uRadius;    // in steps
uniform float uLod;
void main(){
  vec3 t = texture(uTensor, vUv).xyz;
  float f = t.z*2.-1., d = sqrt((t.x-t.y)*(t.x-t.y)+4.*f*f), l1 = .5*(t.x+t.y+d);
  vec2 v = vec2(l1-t.x, -f);
  v = dot(v,v) > 1e-10 ? normalize(v) : vec2(0.,1.);
  float A = d/(t.x+t.y+1e-4);
  vec2 along = v*uRadius*(1.+A), across = vec2(-v.y,v.x)*uRadius/(1.+A);
  vec4 m[8]; vec3 s[8];
  vec3 c0 = texture(uSrc, vUv).rgb;
  for (int k=0;k<8;k++){ m[k] = vec4(c0,1.)*.5; s[k] = c0*c0*.5; }
  for (int j=0;j<16;j++){
    float a = float(j)*.39269908;
    vec2 o = along*cos(a) + across*sin(a);
    int k = j/2, n = (k+(j&1))%8;
    for (int i=1;i<=4;i++){
      float q = float(i)*.25;
      vec3 c = textureLod(uSrc, vUv + o*q*uStep, uLod).rgb;
      float w = exp(-1.6*q*q)*q*.5;
      m[k] += vec4(c,1.)*w; s[k] += c*c*w;
      m[n] += vec4(c,1.)*w; s[n] += c*c*w;
    }
  }
  vec4 sum = vec4(0.);
  for (int k=0;k<8;k++){
    vec3 c = m[k].rgb/m[k].w, var = abs(s[k]/m[k].w - c*c);
    float e = (var.r+var.g+var.b)*900.;
    sum += vec4(c,1.)/(1.+e*e*e);
  }
  frag = vec4(sum.rgb/sum.w, 1.);
}
