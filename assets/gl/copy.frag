uniform sampler2D uSrc;
void main(){ frag = vec4(texture(uSrc, vUv).rgb, 1.); }
