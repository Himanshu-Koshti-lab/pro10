// steadies each line along its direction and pulls its edges together, so an enlarged drawing looks drawn at full size
uniform sampler2D uSrc, uTensor;
uniform vec2 uStep;       // one pixel of the small drawing
vec3 along(vec2 p, vec2 v){
  vec3 s = textureLod(uSrc,p,0.).rgb; float w = 1.;
  for (int i=1;i<=4;i++){
    float x = float(i)*.6, g = exp(-x*x*.35);
    s += (textureLod(uSrc,p+v*uStep*x,0.).rgb + textureLod(uSrc,p-v*uStep*x,0.).rgb)*g; w += 2.*g;
  }
  return s/w;
}
void main(){
  vec3 t = texture(uTensor, vUv).xyz;
  float f = t.z*2.-1., d = sqrt((t.x-t.y)*(t.x-t.y)+4.*f*f), l1 = .5*(t.x+t.y+d), A = d/(t.x+t.y+2e-3);
  vec2 v = vec2(l1-t.x, -f);
  v = dot(v,v) > 1e-10 ? normalize(v) : vec2(0.,1.);
  vec2 n = vec2(-v.y,v.x);
  vec3 c = mix(textureLod(uSrc,vUv,0.).rgb, along(vUv,v), smoothstep(.2,.6,A));
  float m = luma(c), a = luma(textureLod(uSrc,vUv+n*uStep*.8,0.).rgb), b = luma(textureLod(uSrc,vUv-n*uStep*.8,0.).rgb), k = a+b-2.*m;
  // on the dark side of an edge take the darker neighbour, on the light side the lighter one
  vec3 e = along(vUv + n*uStep*.55*((a<b)==(k>0.) ? 1. : -1.), v);
  if ((luma(e)-m)*k > 0.) e = c;
  frag = vec4(mix(c, e, smoothstep(.004,.03,abs(k))*smoothstep(.15,.5,A)), 1.);
}
