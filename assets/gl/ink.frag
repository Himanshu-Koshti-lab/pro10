// barely steps the light and draws soft lines along the edges, close to what the drawing model will make of the photo
uniform sampler2D uSrc, uTensor;
uniform vec2 uStep;
uniform float uLod;       // a touch of blur, so stair steps in the paint do not break the lines
float at(vec2 p){ return luma(textureLod(uSrc, p, uLod).rgb); }
void main(){
  vec3 c = texture(uSrc, vUv).rgb, t = texture(uTensor, vUv).xyz;
  float f = t.z*2.-1., d = sqrt((t.x-t.y)*(t.x-t.y)+4.*f*f), l1 = .5*(t.x+t.y+d);
  vec2 v = vec2(l1-t.x, -f);
  v = dot(v,v) > 1e-10 ? normalize(v) : vec2(0.,1.);
  vec2 n = vec2(-v.y,v.x);
  // narrow minus wide brightness across the edge, averaged along it: smooth, unbroken lines
  float dark = 0., wsum = 0.;
  for (int j=-4;j<=4;j++){
    vec2 p = vUv + v*uStep*float(j)*1.3;
    float w = exp(-float(j*j)*.10), c0 = at(p), a1 = c0, w1 = 1., a2 = c0, w2 = 1.;
    for (int i=1;i<=4;i++){
      float x = float(i)*1.05, g1 = exp(-x*x/2.2), g2 = exp(-x*x/9.);
      float q = at(p+n*uStep*x) + at(p-n*uStep*x);
      a1 += q*g1; w1 += 2.*g1; a2 += q*g2; w2 += 2.*g2;
    }
    dark += w*(a2/w2 - a1/w1); wsum += w;
  }
  dark /= wsum;
  float line = smoothstep(.005,.024,dark);
  // soft steps of light
  float L = luma(c), k = L*6., e = fract(k)-.5;
  float q = (floor(k)+.5+.5*tanh(e*7.)/tanh(3.5))/6.;
  c *= mix(1., (q+.03)/(L+.03), .18);
  vec3 ink = c*vec3(.36,.28,.30);
  frag = vec4(clamp(mix(c, ink, line*.75),0.,1.), 1.);
}
