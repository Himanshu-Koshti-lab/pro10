// which way the edges run around each pixel, so paint and ink can follow them
uniform sampler2D uSrc;
uniform vec2 uStep;
vec3 at(float x, float y){ return texture(uSrc, vUv + uStep*vec2(x,y)).rgb; }
void main(){
  vec3 a=at(-1.,-1.), b=at(0.,-1.), c=at(1.,-1.), d=at(-1.,0.), e=at(1.,0.), f=at(-1.,1.), g=at(0.,1.), h=at(1.,1.);
  vec3 gx = (c+2.*e+h-a-2.*d-f)*.25, gy = (f+2.*g+h-a-2.*b-c)*.25;
  frag = vec4(dot(gx,gx), dot(gy,gy), dot(gx,gy)*.5+.5, 1.);
}
