uniform sampler2D uSrc;
uniform vec2 uBSize;
void main(){
  float r = max(1.,(.007 + .031*uBlurAmt) * min(uBSize.x,uBSize.y) * .13);
  vec2 d = r/uBSize;
  vec3 s = texture(uSrc,vUv).rgb*2.;
  s += texture(uSrc,vUv+d*vec2(1,0)).rgb + texture(uSrc,vUv-d*vec2(1,0)).rgb;
  s += texture(uSrc,vUv+d*vec2(0,1)).rgb + texture(uSrc,vUv-d*vec2(0,1)).rgb;
  s += texture(uSrc,vUv+d*.707).rgb + texture(uSrc,vUv-d*.707).rgb;
  s += texture(uSrc,vUv+d*vec2(.707,-.707)).rgb + texture(uSrc,vUv-d*vec2(.707,-.707)).rgb;
  frag = vec4(min(toPerc(s*.1),1.),1.);
}
