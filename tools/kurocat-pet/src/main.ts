// SPDX-License-Identifier: GPL-3.0-only
import * as THREE from 'three';
import { PetModel,type Kind,type Motion } from './model';
const canvas=document.getElementById('pet') as HTMLCanvasElement;
const still=document.getElementById('still') as HTMLImageElement;
const aliases:Record<string,Kind>={CAT:'CAT',ORANGE:'CAT','ORANGE-TABBY':'CAT',RABBIT:'RABBIT',WHITE:'RABBIT',RAGDOLL:'RABBIT',BEAR:'BEAR',GRAY:'BEAR',BLACK:'BEAR'};
const motions=new Set<Motion>(['IDLE','PET','GREET','THINK','HAPPY','YAWN']);
let kind:Kind='CAT',motion:Motion='IDLE',actionId=0,reduced=false,active=true,start=performance.now();
let scene:THREE.Scene|null=null,renderer:THREE.WebGLRenderer|null=null,camera:THREE.PerspectiveCamera|null=null,cat:PetModel|null=null;
let timer=0,shaderFailed=false,disposed=false,readyKind:Kind|null=null;
let width=0,height=0,pixelRatio=0;
let mode:'loading'|'webgl'|'fallback'='loading';
const state=()=>({ready:api.ready,mode:api.mode,kind,motion,actionId,reducedMotion:reduced,active});
const api={
  ready:false,mode,frameCount:0,
  setState(k:unknown,m:unknown,a:unknown,rm:unknown,ac:unknown){
    const next=aliases[String(k).toUpperCase()]||'CAT';
    const candidate=String(m).toUpperCase() as Motion;
    const nextMotion=motions.has(candidate)?candidate:'IDLE';
    const nextAction=typeof a==='number'&&Number.isFinite(a)?Math.trunc(a):0;
    const changed=next!==kind||nextMotion!==motion||nextAction!==actionId;
    if(!changed && reduced===Boolean(rm) && active===Boolean(ac))return state();
    kind=next;motion=nextMotion;actionId=nextAction;
    reduced=Boolean(rm);active=Boolean(ac);
    if(changed)start=performance.now();
    stop();
    if(api.mode==='fallback'){showFallback();return state();}
    if(renderer){
      try{updateModel();render(true);if(active&&!reduced)queue();}catch(e){fallback(e);}
    }
    return state();
  },
  // Local developer/snapshot method returns only the model canvas, never page content.
  snapshot(){if(api.mode!=='webgl')return null;render(true);return api.mode==='webgl'?canvas.toDataURL('image/png'):null;}
};
(window as any).huePet=api;
function setMode(value:typeof mode){mode=value;api.mode=value;}
function stop(){if(timer){window.clearTimeout(timer);timer=0;}}
function showFallback(){
  stop();canvas.hidden=true;still.hidden=false;setMode('fallback');api.ready=false;
  const src='fallback-'+kind.toLowerCase()+'.png';
  if(still.getAttribute('src')===src&&still.complete&&still.naturalWidth>0){api.ready=true;return;}
  still.onload=()=>{api.ready=true;};still.onerror=()=>{api.ready=false;};
  still.src=src;
}
function fallback(error:unknown){
  console.warn('[HUE pet] local 3D unavailable',String(error).slice(0,180));stop();
  cat?.dispose();cat=null;renderer?.dispose();renderer=null;showFallback();
}
function updateModel(){
  if(!scene||readyKind===kind&&cat)return;
  cat?.dispose();cat=new PetModel(kind,scene);readyKind=kind;
}
function dimensions(){
  if(!renderer||!camera)return;
  const w=Math.max(1,Math.min(440,canvas.clientWidth||document.documentElement.clientWidth));
  const h=Math.max(1,Math.min(440,canvas.clientHeight||document.documentElement.clientHeight));
  const dpr=Math.min(1.65,window.devicePixelRatio||1,640/Math.max(w,h));
  if(width===w&&height===h&&pixelRatio===dpr)return;
  if(pixelRatio!==dpr)renderer.setPixelRatio(dpr);
  renderer.setSize(w,h,false);
  width=w;height=h;pixelRatio=dpr;
  camera.aspect=w/h;camera.fov=2*Math.atan(Math.tan(22*Math.PI/360)/Math.min(1,camera.aspect))*180/Math.PI;
  camera.updateProjectionMatrix();
}
function render(force=false){
  if(!renderer||!scene||!camera||!cat)return;
  if(!force&&(!active||document.hidden||disposed))return;
  dimensions();
  const now=performance.now();
  const elapsed=(now-start)/1000;
  const stillTime=motion==='IDLE'?0:motion==='THINK'?.65:.65;
  cat.pose(motion,reduced?0:now/1000,reduced?stillTime:elapsed,reduced);
  renderer.render(scene,camera);
  api.frameCount++;
  if(shaderFailed){fallback('shader compilation');return;}
  canvas.hidden=false;still.hidden=true;setMode('webgl');api.ready=true;
}
function queue(){
  if(timer||disposed||!renderer||!active||reduced||document.hidden)return;
  const elapsed=(performance.now()-start)/1000;
  const moving=motion!=='IDLE'&&motion!=='THINK'&&elapsed<2.0;
  timer=window.setTimeout(()=>{
    timer=0;try{render();queue();}catch(e){fallback(e);}
  },moving?66:100); // 15 fps action, only 10 fps foreground idle.
}
function init(){
  try{
    // No remote assets, permissions, network or external profile. Transparent local WebGL2 only.
    renderer=new THREE.WebGLRenderer({canvas,alpha:true,antialias:true,powerPreference:'low-power',preserveDrawingBuffer:false});
    renderer.setClearColor(0x000000,0);renderer.outputColorSpace=THREE.SRGBColorSpace;
    renderer.debug.checkShaderErrors=true;
    renderer.debug.onShaderError=(gl,program,vs,fs)=>{
      shaderFailed=true;
      console.error('[HUE pet] WebGL shader error',gl.getProgramInfoLog(program),gl.getShaderInfoLog(vs),gl.getShaderInfoLog(fs));
    };
    scene=new THREE.Scene();camera=new THREE.PerspectiveCamera(22,1,.1,50);
    camera.position.set(.35,1.60,7.4);camera.lookAt(.27,1.15,0);
    updateModel();render(true);queue();
  }catch(e){fallback(e);}
}
canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();fallback('context lost');});
document.addEventListener('visibilitychange',()=>{if(document.hidden){stop();}else if(active){try{render(true);queue();}catch(e){fallback(e);}}});
window.addEventListener('resize',()=>{if(renderer&&active){try{render(true);}catch(e){fallback(e);}}});
window.addEventListener('pagehide',()=>{disposed=true;stop();cat?.dispose();cat=null;renderer?.dispose();renderer=null;},{once:true});
init();
