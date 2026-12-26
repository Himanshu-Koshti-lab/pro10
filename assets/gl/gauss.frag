uniform sampler2D uSrc;
uniform vec2 uDir;
void main(){
  vec4 s = texture(uSrc, vUv) * .1964826;
  s += (texture(uSrc, vUv+uDir*1.411765) + texture(uSrc, vUv-uDir*1.411765)) * .2969069;
  s += (texture(uSrc, vUv+uDir*3.294118) + texture(uSrc, vUv-uDir*3.294118)) * .0944704;
  s += (texture(uSrc, vUv+uDir*5.176471) + texture(uSrc, vUv-uDir*5.176471)) * .0103814;
  frag = s;
}
