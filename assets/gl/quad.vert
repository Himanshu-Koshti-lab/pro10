out vec2 vUv;
uniform mat4 uTex;
void main(){
  vec2 p = vec2(float((gl_VertexID<<1)&2), float(gl_VertexID&2));
  vUv = (uTex * vec4(p,0.,1.)).xy;
  gl_Position = vec4(p*2.-1.,0.,1.);
}
