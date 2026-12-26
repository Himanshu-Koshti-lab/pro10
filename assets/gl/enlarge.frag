// smooth enlargement (Catmull-Rom) of the small drawing
uniform sampler2D uSrc;
void main(){
  vec2 n = vec2(textureSize(uSrc,0)), p = vUv*n, c = floor(p-.5)+.5, f = p-c;
  vec2 w0 = f*(-.5+f*(1.-.5*f)), w1 = 1.+f*f*(-2.5+1.5*f), w2 = f*(.5+f*(2.-1.5*f)), w3 = f*f*(-.5+.5*f), w = w1+w2;
  vec2 a = (c-1.)/n, b = (c+w2/w)/n, d = (c+2.)/n;
  frag = vec4(clamp((textureLod(uSrc,vec2(a.x,a.y),0.).rgb*w0.x + textureLod(uSrc,vec2(b.x,a.y),0.).rgb*w.x + textureLod(uSrc,vec2(d.x,a.y),0.).rgb*w3.x)*w0.y
            + (textureLod(uSrc,vec2(a.x,b.y),0.).rgb*w0.x + textureLod(uSrc,vec2(b.x,b.y),0.).rgb*w.x + textureLod(uSrc,vec2(d.x,b.y),0.).rgb*w3.x)*w.y
            + (textureLod(uSrc,vec2(a.x,d.y),0.).rgb*w0.x + textureLod(uSrc,vec2(b.x,d.y),0.).rgb*w.x + textureLod(uSrc,vec2(d.x,d.y),0.).rgb*w3.x)*w3.y,0.,1.),1.);
}
