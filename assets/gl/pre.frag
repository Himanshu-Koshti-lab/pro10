// background only, linear light, premultiplied, so the subject never smears into the blur
uniform sampler2D uSrc;
void main(){
  vec3 c = texture(uSrc, vUv).rgb;
  float w = coc(vUv, c) + .0004;
  vec3 l = toLin(c);
  l *= 1. + 1.8 * smoothstep(.90,1.,max(c.r,max(c.g,c.b)));   // clipped lights bloom into discs
  frag = vec4(l*w, w);
}
