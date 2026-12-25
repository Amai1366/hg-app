// SPDX-License-Identifier: GPL-3.0-only
// Local scene adaptation of KuroCat's MIT visual geometry and pose formulas.
// Upstream copyright and source pointers are retained in src/upstream and KuroCat-LICENSE.txt.
import * as THREE from 'three';
import { BUILTIN_WEB_CATS } from './upstream/builtinCats';
import { resolveFurPalette3D,FurShaderSystem,type FurPalette3D,type PlushFurConfig } from './upstream/furShader3d';
import { CatGeometry,HEAD_CY,BODY_H,EYE_MAX_RX,EYE_MAX_RY } from './upstream/catGeometry';
import { makeSoftShadowTex,makeBlushTexture,createEyeShaderMaterial } from './upstream/face';
import { createCleanLimb,createCapGeometry,TaperTube3D,clamp,mix,smoothstep } from './upstream/geometry';
import type { CatSkinConfig } from './upstream/catSkins';

export type Kind='CAT'|'RABBIT'|'BEAR';
export type Motion='IDLE'|'PET'|'GREET'|'THINK'|'HAPPY'|'YAWN';
export const SKIN_IDS:Record<Kind,string>={CAT:'orange-tabby',RABBIT:'ragdoll',BEAR:'black'};
const skinOf=(kind:Kind):CatSkinConfig=>BUILTIN_WEB_CATS.find(s=>s.id===SKIN_IDS[kind])!;
type Eye = { s:-1|1, mesh:THREE.Mesh, mat:THREE.ShaderMaterial, closed:THREE.Mesh, squint:THREE.Mesh, happy:THREE.Mesh, blush:THREE.Mesh };
type Arm = { s:-1|1, limb:ReturnType<typeof createCleanLimb>, paw:THREE.Mesh, shoulder:THREE.Vector3, c1:THREE.Vector3, c2:THREE.Vector3, hand:THREE.Vector3 };
const v=(x=0,y=0,z=0)=>new THREE.Vector3(x,y,z);
const sides=[-1,1] as const;
const softMaterial=(color:string,opacity=1)=>new THREE.MeshBasicMaterial({color,opacity,transparent:opacity<1,depthTest:true,depthWrite:opacity>=1,polygonOffset:true,polygonOffsetFactor:-2,polygonOffsetUnits:-2});

// Original KuroCat resting tail spline coordinates, catEngine3d.ts:1792–1810.
const tailCoords = [[.56,.24,-.14],[.84,.16,-.18],[1.10,.24,-.20],[1.26,.42,-.18],[1.36,.56,-.16],[1.48,.62,-.14]];
const plumeCoords = [[.50,.17,-.14],[.76,.14,-.15],[1.01,.19,-.13],[1.20,.32,-.10],[1.31,.50,-.07],[1.33,.67,-.05]];

export class PetModel {
  readonly root=new THREE.Group();
  readonly shadow:THREE.Mesh;
  private readonly head=new THREE.Group();
  private readonly fur=new FurShaderSystem();
  private readonly geo:CatGeometry;
  private readonly p:FurPalette3D;
  private readonly skin:CatSkinConfig;
  private readonly cfg:PlushFurConfig;
  private readonly eyes:Eye[]=[];
  private readonly ears:{group:THREE.Group,s:-1|1}[]=[];
  private readonly arms:Arm[]=[];
  private readonly paws:THREE.Mesh[]=[];
  private readonly mouth:TaperTube3D;
  private readonly yawnGroup=new THREE.Group();
  private readonly tail:ReturnType<typeof createCleanLimb>;
  private readonly tailCurve:THREE.CatmullRomCurve3;
  private readonly tailRest:THREE.Vector3[];
  private readonly tailPoint=v();
  private readonly temp=v();
  private readonly ruff:THREE.Mesh|null;
  private readonly eyePatchRx:number;
  private readonly eyePatchRy:number;
  private readonly earTilt:number;
  private bendX=0; private bendZ=0; private squash=0; private belly=0;
  constructor(kind:Kind,scene:THREE.Scene) {
    this.skin=skinOf(kind);
    this.p=resolveFurPalette3D(this.skin,'3d');
    this.cfg={amount:this.skin.id==='ragdoll'?1:.90,fluffRadius:this.skin.id==='ragdoll'?.062:.051,silverSheen:.65,ghostStripes:.26,bellyFrost:.68};
    this.fur.applyPalette(this.p,this.skin.spots||[]);
    this.fur.setPlushFur(this.cfg);
    this.fur.uniforms.uArmOpaque.value=1;
    const whisker=softMaterial(this.p.whisker,this.p.whiskerOpacity);
    const eyebrow=softMaterial(this.p.eyebrow||this.p.lid);
    this.mouth=new TaperTube3D(24,4,softMaterial(this.p.mouth||this.p.lid,this.p.mouth?1:0),12);
    this.geo=new CatGeometry(this.skin,whisker,this.mouth,eyebrow,this.cfg);
    const contour=this.geo.currentContour, hw=contour.headWidth, chubby=contour.bodyChubbiness;
    const bodyGeo=this.geo.buildBodyGeometry();
    const body=new THREE.Mesh(bodyGeo,this.fur.createMaterial('CAT_BODY'));
    body.frustumCulled=false;
    this.root.add(body);
    scene.add(this.root);
    // Exact KuroCat fur shell technique (GPU-deformed volumetric shells).
    [0.25,.50,.75,1].forEach((frac,index)=>{
      const shell=new THREE.Mesh(bodyGeo,this.fur.createPlushShellMaterial('CAT_BODY',frac));
      shell.frustumCulled=false;shell.renderOrder=2+index;this.root.add(shell);
    });

    this.shadow=new THREE.Mesh(new THREE.PlaneGeometry(2.15,1.75),
      new THREE.MeshBasicMaterial({map:makeSoftShadowTex(),transparent:true,depthWrite:false,opacity:.70}));
    this.shadow.rotation.x=-Math.PI/2;this.shadow.position.set(.04,.003,.02);
    scene.add(this.shadow);
    this.root.add(this.head);
    this.head.position.y=HEAD_CY;
    const earGeo=this.geo.buildEarGeometry(contour.earShape);
    const earMountX=(.295*mix(1,hw,.78)+contour.jawSquareness*.075)*contour.earSpacing;
    const earMountY=.255+contour.jawSquareness*.105;
    const earMountZ=-.015;
    this.earTilt=.06+contour.earTilt;
    for(const s of sides){
      const group=new THREE.Group();
      group.position.set(s*earMountX,earMountY,earMountZ);
      group.scale.set(contour.earScale,contour.earScale*1.04,contour.earScale);
      const mesh=new THREE.Mesh(earGeo,this.fur.createMaterial('EAR',s));
      mesh.scale.set(1,1,.56);group.add(mesh);
      [.33,.67,1].forEach((frac,index)=>{
        const shell=new THREE.Mesh(earGeo,this.fur.createPlushShellMaterial('EAR',frac));
        shell.scale.copy(mesh.scale);shell.renderOrder=2+index;group.add(shell);
      });
      this.head.add(group);this.ears.push({group,s});
    }
    // Original Ragdoll layered cheek tufts and chest ruff, not approximate spheres.
    if(contour.faceShape==='yuumi'){
      const tufts=new THREE.Mesh(this.geo.buildYuumiCheekTuftsGeometry(hw),this.fur.createMaterial('CAT_BODY',0,true));
      this.head.add(tufts);
      this.ruff=new THREE.Mesh(this.geo.buildYuumiNeckRuffGeometry(hw,chubby),this.fur.createMaterial('CAT_BODY',0,true));
      this.ruff.position.y=1.20;this.root.add(this.ruff);
    }else this.ruff=null;

    const eyeScale=contour.eyeScale,eyeAspect=contour.eyeAspect;
    this.eyePatchRx=EYE_MAX_RX*Math.max(1,eyeScale*1.05)*(this.skin.eyeEyeliner?1.38:1);
    this.eyePatchRy=EYE_MAX_RY*Math.max(1,eyeScale*eyeAspect*1.05)*(this.skin.eyeEyeliner?1.20:1);
    const ly=.105-contour.eyeOffsetY*.085;
    for(const s of sides){
      const lx=s*.232*contour.eyeSpacing;
      const mat=createEyeShaderMaterial(s);
      mat.uniforms.uEyeTop.value.set(s===1&&this.p.rightEyeTop?this.p.rightEyeTop:this.p.eyeTop);
      mat.uniforms.uEyeBottom.value.set(s===1&&this.p.rightEyeBottom?this.p.rightEyeBottom:this.p.eyeBottom);
      mat.uniforms.uPupilCol.value.set(this.p.pupil);
      mat.uniforms.uLashCol.value.set(this.p.isDarkFur?'#0b0c10':this.p.lid);
      mat.uniforms.uRestSquint.value=contour.eyeSquint;
      mat.uniforms.uRestCross.value=this.p.restCross??0;
      mat.uniforms.uLowerSquint.value=this.p.lowerSquint??0;
      mat.uniforms.uEyelinerAmt.value=this.p.eyelinerAmt??0;
      mat.uniforms.uPupilShape.value=contour.pupilShape==='round'?1:contour.pupilShape==='slit'?2:contour.pupilShape==='dot'?3:0;
      mat.uniforms.uLimbalAmt.value=this.p.isDarkFur?.22:.56;
      mat.uniforms.uEyeliner.value=this.skin.eyeEyeliner?1:0;
      mat.uniforms.uShineAmt.value=this.p.eyeCatchlight?1:0;
      mat.uniforms.uCatchlightStyle.value=this.p.eyeCatchlightStyle==='single'?1:this.p.eyeCatchlightStyle==='star'?3:2;
      const mesh=new THREE.Mesh(this.geo.makeCurvedFacePatchGeo(lx,ly,this.eyePatchRx,this.eyePatchRy,.024,20),mat);
      mesh.renderOrder=10;
      const makeArc=(variant:'closed'|'squint'|'happy')=>{
        const tube=new TaperTube3D(18,6,softMaterial(variant==='squint'?this.p.squintLine:this.p.lid),14);
        tube.update((t,out)=>{
          const x=lx+mix(-.132*eyeScale,.132*eyeScale,t);
          const y=variant==='closed'?ly-.042*eyeScale*Math.sin(t*Math.PI):
            variant==='squint'?ly-.012*eyeScale*Math.sin(t*Math.PI)-s*(t-.5)*.016*eyeScale:
            ly-.014+.050*eyeScale*Math.sin(t*Math.PI);
          out.set(x,y,this.geo.surfaceZ(x,y)+.028);
        },t=>(variant==='squint'?.011:.012)+.005*Math.sin(t*Math.PI));
        tube.mesh.visible=false;this.head.add(tube.mesh);return tube.mesh;
      };
      const blush=new THREE.Mesh(this.geo.makeCurvedFacePatchGeo(lx+s*.06*hw,ly-.155,.10*contour.blushScale,.056*contour.blushScale,.016,8),
        new THREE.MeshBasicMaterial({color:this.p.blush||'#ec9aa6',map:makeBlushTexture(),transparent:true,opacity:.0,depthWrite:false}));
      blush.renderOrder=9;this.head.add(blush,mesh);
      this.eyes.push({s,mesh,mat,closed:makeArc('closed'),squint:makeArc('squint'),happy:makeArc('happy'),blush});
    }
    const whiskerMesh=new THREE.Mesh(this.geo.buildWhiskersGeometry(),whisker);whiskerMesh.renderOrder=12;this.head.add(whiskerMesh);
    if(contour.eyebrowStyle!=='none'){const b=new THREE.Mesh(this.geo.buildEyebrowsGeometry(contour),eyebrow);b.renderOrder=13;this.head.add(b);}
    const ny=-.042-contour.noseOffsetY*.055;
    const nose=new THREE.Mesh(this.geo.buildNoseGeometry(contour.noseShape,contour.noseScale),softMaterial(this.p.nose||'#38272e'));
    nose.position.set(0,ny,this.geo.surfaceZ(0,ny)+.024);nose.renderOrder=12;nose.visible=Boolean(this.p.nose);
    this.head.add(nose);
    this.geo.updateMouthTube(contour.mouthShape,contour.mouthScale,ny,contour.mouthOffsetY);
    this.mouth.mesh.visible=Boolean(this.p.mouth);this.head.add(this.mouth.mesh);
    // Original KuroCat yawn contour and nested tongue, catEngine3d.ts:2701–2738.
    const yawnY=-.092-contour.mouthOffsetY*.048;
    const yawnShape=new THREE.Shape();
    yawnShape.moveTo(0,-.008);yawnShape.quadraticCurveTo(.036,.005,.068,-.014);
    yawnShape.bezierCurveTo(.082,-.048,.058,-.104,0,-.104);
    yawnShape.bezierCurveTo(-.058,-.104,-.082,-.048,-.068,-.014);
    yawnShape.quadraticCurveTo(-.036,.005,0,-.008);
    const mouth=new THREE.Mesh(new THREE.ShapeGeometry(yawnShape,18),softMaterial('#6d2c3e'));
    const tongueShape=new THREE.Shape();
    tongueShape.moveTo(-.046,-.064);tongueShape.quadraticCurveTo(0,-.045,.046,-.064);
    tongueShape.bezierCurveTo(.042,-.097,-.042,-.097,-.046,-.064);
    const tongue=new THREE.Mesh(new THREE.ShapeGeometry(tongueShape,14),softMaterial('#ff9bb3'));
    mouth.renderOrder=15;tongue.renderOrder=16;tongue.position.z=.004;
    this.yawnGroup.add(mouth,tongue);
    this.yawnGroup.position.set(0,yawnY,Math.max(this.geo.surfaceZ(0,yawnY),this.geo.surfaceZ(0,yawnY-.06))+.030);
    this.yawnGroup.rotation.x=.14;this.yawnGroup.visible=false;this.head.add(this.yawnGroup);

    const pawGeo=this.geo.makePlushPawGeo(),pawMat=this.fur.createMaterial('PAW');
    for(const s of sides){
      const hind=new THREE.Mesh(pawGeo,pawMat);hind.scale.set(.185,.11,.165);
      hind.position.set(s*.56,.065,.34);hind.rotation.y=s*.24;this.root.add(hind);this.paws.push(hind);
    }
    const capStart=createCapGeometry(0),capEnd=createCapGeometry(1);
    for(const s of sides){
      const limb=createCleanLimb(this.root,{segments:20,radial:12,fill:this.fur.createMaterial('ARM',s),capGeoStart:capStart,capGeoEnd:capEnd,order:18,capStart:false});
      const paw=new THREE.Mesh(pawGeo,pawMat);paw.renderOrder=20;
      paw.scale.set(.138,.092,.128);this.root.add(paw);
      this.arms.push({s,limb,paw,shoulder:v(),c1:v(),c2:v(),hand:v()});
    }
    this.tailRest=(this.geo.tailStyle==='plume'?plumeCoords:tailCoords).map(q=>v(q[0],q[1],q[2]));
    this.tailCurve=new THREE.CatmullRomCurve3(this.tailRest.map(q=>q.clone()),false,'catmullrom',.5);
    this.tail=createCleanLimb(this.root,{segments:28,radial:14,fill:this.fur.createMaterial('TAIL'),capGeoStart:capStart,capGeoEnd:capEnd,capStart:false});
    this.pose('IDLE',0,0,true);
  }

  private attach(local:THREE.Vector3,out:THREE.Vector3){
    const w=smoothstep(.14,1.75,local.y)**1.45;
    const swell=1+this.belly*(1-smoothstep(.65,1.30,local.y))*smoothstep(0,.25,local.y);
    return out.set(local.x*swell+this.bendX*w,local.y*(1-this.squash*smoothstep(.18,BODY_H,local.y)),local.z*swell+this.bendZ*w);
  }

  /** Adapted original KuroCat wave / cheer / yawn / chin-rest / pet pose envelopes.
   * The only inputs are a local UI motion enum and time; no desktop activity or audio.
   */
  pose(motion:Motion,t:number,elapsed:number,reduced:boolean){
    const duration=motion==='GREET'?1.7:motion==='HAPPY'?1.65:motion==='YAWN'?2.0:1.4;
    const u=clamp(elapsed/duration,0,1);
    const active=motion==='IDLE'||motion==='THINK'||u<1;
    const wave=motion==='GREET'&&active?smoothstep(0,.16,u)*(1-smoothstep(.82,1,u)):0;
    const cheer=motion==='HAPPY'&&active?smoothstep(0,.14,u)*(1-smoothstep(.82,1,u)):0;
    const pet=motion==='PET'&&active?smoothstep(0,.16,u)*(1-smoothstep(.76,1,u)):0;
    const think=motion==='THINK'?1:0;
    const idleYawn=motion==='IDLE'&&!reduced?((t%30)-20)/2:0;
    const yawnU=motion==='YAWN'&&active?u:idleYawn;
    const yawn=(motion==='YAWN'&&active||idleYawn>0&&idleYawn<1)?smoothstep(.06,.34,yawnU)*(1-smoothstep(.68,.94,yawnU)):0;
    const wavePhase=elapsed*9.2,cheerPhase=elapsed*8.4,thinkPhase=t*2;
    const motionT=reduced?0:t;
    this.squash=pet*.06-yawn*.06-cheer*(.07+Math.abs(Math.sin(cheerPhase))*.04)+Math.sin(motionT*2)*.014;
    this.bendX=pet*Math.sin(elapsed*6)*.045;
    this.bendZ=-pet*.05;
    this.belly=Math.sin(motionT*2)*.010;
    const pitch=-.04-yawn*.22-wave*.05-cheer*.10-think*.08+pet*.07;
    const yaw=think*(-.10+Math.sin(thinkPhase*.5)*.06)+Math.sin(motionT*.75)*.025;
    const roll=-.15*wave+Math.sin(cheerPhase)*.10*cheer+(.11+Math.sin(thinkPhase)*.032)*think+pet*.08*Math.sin(elapsed*5);
    this.fur.setBodyDeform(this.bendX,this.bendZ,this.squash,this.belly,pitch,yaw,roll);
    this.head.position.set(this.bendX*.944671,HEAD_CY*(1-this.squash*.8620741),this.bendZ*.944671);
    this.head.rotation.set(pitch,yaw,roll,'YXZ');
    this.head.updateMatrix();
    const hop=cheer*.11*Math.abs(Math.sin(cheerPhase));
    this.root.position.y=hop;this.shadow.scale.setScalar(1-.19*hop);
    (this.shadow.material as THREE.MeshBasicMaterial).opacity=.70-hop*.9;
    if(this.ruff){
      this.ruff.position.set(this.bendX*.6,1.20*(1-this.squash*.74),this.bendZ*.6);
      this.ruff.rotation.set(0,yaw*.22,roll*.2);
    }
    for(const ear of this.ears){
      ear.group.rotation.set(-.06-yawn*.16+think*.04,0,-ear.s*this.earTilt+pet*ear.s*.10*Math.sin(elapsed*7)+.016*Math.sin(motionT*2+ear.s));
    }
    const contour=this.geo.currentContour;
    const eyeScale=contour.eyeScale,eyeAspect=contour.eyeAspect,pMul=contour.pupilScale*eyeScale;
    const blinkTime=motionT%4.8;
    const blink=!reduced&&blinkTime>4.56&&blinkTime<4.78;
    const pShape=contour.pupilShape;
    const irisRx=.156*eyeScale,irisRy=Math.max(.02,.136*eyeScale*eyeAspect);
    let rx=.064*pMul,ry=.094*pMul*eyeAspect;
    if(pShape==='round'){rx=Math.min(.110*pMul,irisRx-.01,irisRy-.007);ry=rx;}
    else if(pShape==='slit'){rx=.030*pMul;ry=.104*pMul*eyeAspect;}
    for(const eye of this.eyes){
      const happy=cheer>.55||yawn>.33;
      const squint=pet>.35;
      eye.mesh.visible=!happy&&!squint&&!blink;eye.closed.visible=blink&&!happy&&!squint;
      eye.happy.visible=happy;eye.squint.visible=squint&&!happy;
      eye.mat.uniforms.uScale.value.set(irisRx/this.eyePatchRx,irisRy/this.eyePatchRy);
      eye.mat.uniforms.uTilt.value=eye.s*(-.06-contour.eyeTilt);
      eye.mat.uniforms.uPupilRad.value.set(rx/irisRx,ry/irisRy);
      eye.mat.uniforms.uPupilCenter.value.set(think*(-.15+Math.sin(thinkPhase*.5)*.045),think*.18);
      eye.mat.uniforms.uCurious.value=wave*.14+think*.12;
      (eye.blush.material as THREE.MeshBasicMaterial).opacity=clamp(pet*.72+cheer*.45,0,.8);
    }
    this.yawnGroup.visible=yawn>.025;
    this.yawnGroup.scale.set(.75+.25*yawn,.28+.78*yawn,1);
    this.mouth.mesh.visible=Boolean(this.p.mouth)&&yawn<.2;
    const chubby=contour.bodyChubbiness;
    for(const arm of this.arms){
      this.attach(this.temp.set(arm.s*.35*chubby,.86,.38*chubby),arm.shoulder);
      this.attach(this.temp.set(arm.s*.24*chubby,.16,.56*chubby),arm.hand);
      if(arm.s===1&&wave>.01){
        this.temp.set(.54+Math.sin(wavePhase)*.14,.02+Math.cos(wavePhase)*.06,.36).applyMatrix4(this.head.matrix);
        arm.hand.lerp(this.temp,wave);
      }
      if(cheer>.01){
        const hop=Math.abs(Math.sin(cheerPhase+(arm.s<0?0:.45)));
        this.temp.set(arm.s*.58+Math.sin(cheerPhase)*.06,-.05+hop*.15,.34).applyMatrix4(this.head.matrix);
        arm.hand.lerp(this.temp,cheer);
      }
      if(arm.s===1&&think){
        this.temp.set(.24,-.15+Math.sin(thinkPhase*2)*.01,this.geo.surfaceZ(.24,-.15)+.115).applyMatrix4(this.head.matrix);
        arm.hand.lerp(this.temp,think);
      }
      // Original KuroCat seated arm cubic curves and tapered radii.
      arm.c1.copy(arm.shoulder).lerp(arm.hand,.36);
      arm.c1.x+=arm.s*.055*chubby;arm.c1.y-=.02;arm.c1.z+=.105*chubby;
      arm.c2.copy(arm.shoulder).lerp(arm.hand,.72);
      arm.c2.x+=arm.s*.022*chubby;arm.c2.y-=.02;arm.c2.z+=.082*chubby;
      arm.limb.update((uu,out)=>{
        const m=1-uu,m2=m*m,u2=uu*uu;
        out.set(m2*m*arm.shoulder.x+3*m2*uu*arm.c1.x+3*m*u2*arm.c2.x+u2*uu*arm.hand.x,
          m2*m*arm.shoulder.y+3*m2*uu*arm.c1.y+3*m*u2*arm.c2.y+u2*uu*arm.hand.y,
          m2*m*arm.shoulder.z+3*m2*uu*arm.c1.z+3*m*u2*arm.c2.z+u2*uu*arm.hand.z);
      },uu=>mix(.142,.102,smoothstep(.12,.96,uu))*(1+.20*Math.sin(clamp(uu,0,.84)/.84*Math.PI))*mix(.8,1,smoothstep(0,.18,uu)));
      arm.paw.position.copy(arm.hand).add(this.temp.set(0,-.006,.016));
      arm.paw.rotation.x=(wave*(arm.s===1?1:0)+cheer)*-.40;
      arm.paw.rotation.z=wave*(arm.s===1?1:0)*Math.sin(wavePhase)*.30;
    }
    this.tailRest.forEach((point,i)=>{
      this.attach(point,this.tailCurve.points[i]);
      const w=i/(this.tailRest.length-1);
      this.tailCurve.points[i].y+=w*w*(Math.sin(motionT*1.7)*.055+cheer*.14);
      this.tailCurve.points[i].z+=w*w*Math.sin(motionT*1.5)*.10;
    });
    this.tailLimbUpdate();
  }
  private tailLimbUpdate(){this.tail.update((u,out)=>this.tailCurve.getPoint(u,out),u=>this.geo.tailRadiusAt(u));}

  dispose(){
    const geometries=new Set<THREE.BufferGeometry>(),materials=new Set<THREE.Material>();
    for(const obj of [this.root,this.shadow]){
      obj.traverse(node=>{
        if(node instanceof THREE.Mesh){geometries.add(node.geometry);for(const mat of Array.isArray(node.material)?node.material:[node.material])materials.add(mat);}
      });
      obj.removeFromParent();
    }
    geometries.forEach(g=>g.dispose());materials.forEach(m=>m.dispose());
  }
}
