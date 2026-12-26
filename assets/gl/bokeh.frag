uniform sampler2D uSrc;   // output of pre
uniform sampler2D uFull;  // original
uniform vec2 uBSize;
void main(){
  float r = (.007 + .031*uBlurAmt) * min(uBSize.x,uBSize.y);
  if (uBlurMode == 2) r *= max(coc(vUv, vec3(0.)), .06);
  const int N = 56;
  float lod = max(0., log2(r*1.6/sqrt(float(N))));
  vec4 s = textureLod(uSrc, vUv, lod);
  for (int i=0;i<N;i++){
    float a = float(i)*2.39996323, q = sqrt((float(i)+.5)/float(N));
    s += textureLod(uSrc, vUv + vec2(cos(a),sin(a))*q*r/uBSize, lod);
  }
  vec3 c = s.a > .02 ? s.rgb/s.a : toLin(textureLod(uFull, vUv, 3.).rgb);
  frag = vec4(c,1.);
}
