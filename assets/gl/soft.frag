// small copy: rgb = colour, a = highlights that will glow
uniform sampler2D uSrc;
uniform float uLod;
void main(){
  vec3 c = textureLod(uSrc, vUv, uLod).rgb;
  float m = max(c.r, max(c.g, c.b));
  frag = vec4(c, smoothstep(.78,1.,m));
}
