// frames of a long exposure add up as light, not as screen values
uniform sampler2D uSrc;
void main(){ frag = vec4(toLin(texture(uSrc, vUv).rgb), 1.); }
