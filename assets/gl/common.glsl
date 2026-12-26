precision highp float;
precision highp int;
precision highp sampler2D;
in vec2 vUv;
out vec4 frag;
uniform mat3 uUp;        // vUv -> upright image coordinates (0,0 = top left as you would view the photo)
uniform vec2 uSize;      // size in pixels of the full image being processed
uniform int uBlurMode;   // 0 off, 1 person mask, 2 object around uSpot
uniform float uBlurAmt;  // 0..1
uniform vec4 uSpot;      // centre x,y (upright), radius, upright aspect (w/h)
uniform sampler2D uMask;
float luma(vec3 c){ return dot(c, vec3(.299,.587,.114)); }
vec3 toLin(vec3 c){ return pow(max(c,0.), vec3(2.2)); }
vec3 toPerc(vec3 c){ return pow(max(c,0.), vec3(1./2.2)); }
// 0 = perfectly sharp, 1 = fully out of focus
float coc(vec2 uv, vec3 rgb){
  vec2 t = (uUp * vec3(uv,1.)).xy;
  if (uBlurMode == 1) {
    vec2 ab = texture(uMask, t).rg;
    float a = ab.r * luma(rgb) + ab.g;
    return 1. - smoothstep(.25,.78,a);
  }
  if (uBlurMode == 2) {
    vec2 d = (t - uSpot.xy) * vec2(uSpot.w,1.) / min(uSpot.w,1.);
    return smoothstep(uSpot.z, uSpot.z*2.6, length(d));
  }
  return 0.;
}
