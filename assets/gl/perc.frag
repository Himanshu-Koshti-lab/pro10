uniform sampler2D uSrc;
void main(){ frag = vec4(min(toPerc(texture(uSrc, vUv).rgb),1.), 1.); }
