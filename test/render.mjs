import pw from '/home/claude/.npm-global/lib/node_modules/playwright/index.js'; import fs from 'fs';
const [,,img,abFile,n,out,opts='{}']=process.argv; const o=JSON.parse(opts);
const S={}; for(const f of fs.readdirSync('assets/gl')) S[f]=fs.readFileSync('assets/gl/'+f,'utf8');
const looks=JSON.parse(fs.readFileSync('/tmp/t/looks.json','utf8').split('\n').find(l=>l.startsWith('[')));
const b=await pw.chromium.launch({args:['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader','--ignore-gpu-blocklist']});
const pg=await b.newPage(); pg.on('console',m=>console.log(m.text())); pg.on('pageerror',e=>console.log('ERR',e.message));
const ab=abFile!=='-'?fs.readFileSync(abFile).toString('base64'):null;
const res=await pg.evaluate(async({S,looks,src,ab,n,o})=>{
 const im=new Image(); im.src=src; await im.decode(); let W=im.width,H=im.height; const sc=o.scale||1; W=Math.round(W*sc);H=Math.round(H*sc);
 const c0=new OffscreenCanvas(W,H); c0.getContext('2d').drawImage(im,0,0,W,H); const px=c0.getContext('2d').getImageData(0,0,W,H).data;
 const cv=document.createElement('canvas'); cv.width=W; cv.height=H; const gl=cv.getContext('webgl2',{preserveDrawingBuffer:true}); gl.getExtension('EXT_color_buffer_float'); gl.getExtension('EXT_color_buffer_half_float');
 const P={}; const sh=(t,s)=>{const x=gl.createShader(t); gl.shaderSource(x,s); gl.compileShader(x); if(!gl.getShaderParameter(x,gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(x)); return x;};
 const prog=f=>P[f]||(P[f]=(()=>{const p=gl.createProgram(); gl.attachShader(p,sh(gl.VERTEX_SHADER,'#version 300 es\n'+S['quad.vert'])); gl.attachShader(p,sh(gl.FRAGMENT_SHADER,'#version 300 es\n'+S['common.glsl']+S[f+'.frag'])); gl.linkProgram(p); if(!gl.getProgramParameter(p,gl.LINK_STATUS)) throw new Error(f+gl.getProgramInfoLog(p)); return p;})());
 const tex=(w,h,ifmt,fmt,ty,data,mip)=>{const t=gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D,t); gl.texImage2D(gl.TEXTURE_2D,0,ifmt,w,h,0,fmt,ty,data); if(mip)gl.generateMipmap(gl.TEXTURE_2D); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,mip?gl.LINEAR_MIPMAP_LINEAR:gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE); return {t,w,h};};
 const fbo=t=>{const f=gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER,f); gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,t.t,0); if(gl.checkFramebufferStatus(gl.FRAMEBUFFER)!==gl.FRAMEBUFFER_COMPLETE) throw new Error('fbo'); t.f=f; return t;};
 const src8=tex(W,H,gl.RGBA8,gl.RGBA,gl.UNSIGNED_BYTE,px,true);
 const mask=ab?tex(n,n,gl.RG16F,gl.RG,gl.FLOAT,new Float32Array(Uint8Array.from(atob(ab),c=>c.charCodeAt(0)).buffer),false):tex(1,1,gl.RG16F,gl.RG,gl.FLOAT,new Float32Array([0,1]),false);
 const min=Math.min(W,H); const ss=480/min; const sw=Math.round(W*ss),shh=Math.round(H*ss); const s1=fbo(tex(sw,shh,gl.RGBA8,gl.RGBA,gl.UNSIGNED_BYTE,null)),s2=fbo(tex(sw,shh,gl.RGBA8,gl.RGBA,gl.UNSIGNED_BYTE,null));
 const bw=W>>1,bh=H>>1; const b0=fbo(tex(bw,bh,gl.RGBA16F,gl.RGBA,gl.HALF_FLOAT,null,true)),b1=fbo(tex(bw,bh,gl.RGBA16F,gl.RGBA,gl.HALF_FLOAT,null)),b2=fbo(tex(bw,bh,gl.RGBA8,gl.RGBA,gl.UNSIGNED_BYTE,null));
 const draw=(f,dst,flip,tx,u)=>{const p=prog(f); gl.useProgram(p); gl.bindFramebuffer(gl.FRAMEBUFFER,dst?dst.f:null); gl.viewport(0,0,dst?dst.w:W,dst?dst.h:H);
  const L=n=>gl.getUniformLocation(p,n); gl.uniformMatrix4fv(L('uTex'),false,flip?[1,0,0,0, 0,-1,0,0, 0,0,1,0, 0,1,0,1]:[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]); gl.uniformMatrix3fv(L('uUp'),false,[1,0,0,0,1,0,0,0,1]); gl.uniform2f(L('uSize'),W,H);
  let i=0; tx={...tx,uMask:mask}; for(const k in tx){gl.activeTexture(gl.TEXTURE0+i); gl.bindTexture(gl.TEXTURE_2D,tx[k].t); gl.uniform1i(L(k),i++);} u(L); gl.drawArrays(gl.TRIANGLES,0,3); const e=gl.getError(); if(e) throw new Error(f+' gl '+e);};
 draw('soft',s1,false,{uSrc:src8},L=>gl.uniform1f(L('uLod'),Math.max(0,Math.log2(min/480))));
 for(let i=0;i<3;i++){const r=[1,2,3][i]*1.4; draw('gauss',s2,false,{uSrc:s1},L=>gl.uniform2f(L('uDir'),r/sw,0)); draw('gauss',s1,false,{uSrc:s2},L=>gl.uniform2f(L('uDir'),0,r/shh));}
 const outs=[];
 for(const l of looks){ if(o.only&&!o.only.includes(l.name)) continue;
  const mode=o.mode??l.blur, amt=o.amt??l.amt; const bu=L=>{gl.uniform1i(L('uBlurMode'),mode); gl.uniform1f(L('uBlurAmt'),amt); gl.uniform4f(L('uSpot'),...(o.spot||[.5,.5,.18]),W/H);};
  if(mode){ draw('pre',b0,false,{uSrc:src8},bu); gl.bindTexture(gl.TEXTURE_2D,b0.t); gl.generateMipmap(gl.TEXTURE_2D); const z=L=>{bu(L);gl.uniform2f(L('uBSize'),bw,bh);}; draw('bokeh',b1,false,{uSrc:b0,uFull:src8},z); draw('fill',b2,false,{uSrc:b1},z);}
  draw('grade',null,true,{uSrc:src8,uSoft:s1,uBokeh:b2},L=>{bu(L); gl.uniform1fv(L('uP'),l.p); gl.uniform3fv(L('uBand'),l.band); gl.uniform3fv(L('uShadow'),l.shadow); gl.uniform3fv(L('uHigh'),l.high); gl.uniform3fv(L('uMono'),l.mono); gl.uniform3fv(L('uGlow'),l.glow); gl.uniform1f(L('uSeed'),7);});
  outs.push([l.name,cv.toDataURL('image/jpeg',.93)]);
 } return outs;
},{S,looks,src:'data:image/png;base64,'+fs.readFileSync(img).toString('base64'),ab,n:+n,o});
for(const [k,d] of res) fs.writeFileSync(`${out}_${k.replace(/\W+/g,'')}.jpg`,Buffer.from(d.split(',')[1],'base64'));
await b.close();
