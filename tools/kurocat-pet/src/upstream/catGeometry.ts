// SPDX-License-Identifier: MIT
// Copyright (c) 2026 KuroCat Contributors
// Extracted from qianyiai/KuroCat commit 1129f5989c2c2265a78727ef3dec11b15df46c30; see KuroCat-LICENSE.txt.
import * as THREE from 'three';
import { clamp,mix,smoothstep,mergeStaticGeometries,TaperTube3D } from './geometry';
import { resolveCatContour,type CatContourResolved,type CatSkinConfig,type CatEarShape } from './catSkins';
import type { PlushFurConfig } from './furShader3d';
export const BODY_H=1.98, HEAD_CY=1.56,Z_SCALE=.82,EYE_MAX_RX=.175,EYE_MAX_RY=.160;
export class CatGeometry {
  currentContour: CatContourResolved;
  outlineSamplePts: THREE.Vector3[]=[];
  tailStyle: 'classic'|'plume';
  tailFluffy: boolean;
  plushFurConfig: PlushFurConfig|null;
  constructor(skin:CatSkinConfig,public whiskerMat:THREE.Material,public mouthTube:TaperTube3D,public eyebrowMat:THREE.Material, cfg:PlushFurConfig){
    this.currentContour=resolveCatContour(skin);
    this.tailStyle=skin.tailStyle==='plume'?'plume':'classic';
    this.tailFluffy=Boolean(skin.tailFluffy);
    this.plushFurConfig=cfg;
  }
  buildBodyGeometry(): THREE.LatheGeometry {
    const contour=this.currentContour;
    const hw=contour.headWidth, jawSq=contour.jawSquareness, chubby=contour.bodyChubbiness;
    const isFox=contour.faceShape==='fox', isOval=contour.faceShape==='oval';
    const isWide=contour.faceShape==='wide', isYuumi=contour.faceShape==='yuumi';
    const isSmoothDome=contour.earShape==='none';
    const ctrlPts: Array<[number, number]> = isYuumi
      ? [
          [0.0, 0.0],
          [0.46 * mix(1, chubby, 0.65), 0.006],
          [0.60 * chubby, 0.06],
          [0.74 * chubby, 0.19],
          [0.78 * chubby, 0.43],
          [0.73 * chubby, 0.67],
          [0.63 * chubby, 0.91],
          [0.46 * mix(chubby, hw, 0.22), 1.15],
          [0.56 * hw * (1 + jawSq * 0.04), 1.30],
          [0.71 * hw * (1 + jawSq * 0.04), 1.48],
          [0.64 * hw * (1 + jawSq * 0.06), 1.68],
          [0.50 * hw * (1 + jawSq * 0.12), 1.86],
          [0.32 * hw * (1 + jawSq * 0.25), 1.946 - jawSq * 0.015],
          [0.0, BODY_H - jawSq * 0.02],
        ]
      : [
          [0.0, 0.0],
          [0.46 * mix(1, chubby, 0.65), 0.006],
          [0.60 * chubby, 0.06],
          [0.74 * chubby, 0.19],
          [0.80 * chubby, 0.43],
          [0.76 * chubby, 0.67],
          [0.68 * chubby, 0.91],
          [(isSmoothDome ? 0.65 : 0.60) * mix(chubby, hw, 0.25), 1.12],
          [(isSmoothDome ? 0.655 : 0.57) * mix(chubby, hw, 0.55) * (1 + jawSq * 0.06 - (isFox ? 0.08 : 0)), 1.32],
          [
            (isSmoothDome ? 0.665 : 0.65) * hw * (isFox ? 0.90 : isWide ? 1.04 : 1.0) * (1 + jawSq * 0.05),
            1.50,
          ],
          [
            (isSmoothDome ? 0.61 : 0.61) * hw * (1 + jawSq * 0.08) * (isOval ? 0.96 : 1.0),
            isSmoothDome ? 1.71 : 1.69,
          ],
          [
            (isSmoothDome ? 0.46 : 0.52) * hw * (1 + jawSq * 0.18) * (isOval ? 0.95 : 1.0),
            isSmoothDome ? 1.90 : 1.87,
          ],
          [
            (isSmoothDome ? 0.24 : 0.34) * hw * (1 + jawSq * 0.38),
            isSmoothDome ? 2.005 : 1.948 - jawSq * 0.018 + (isOval ? 0.025 : 0),
          ],
          [0.0, isSmoothDome ? BODY_H + 0.064 : BODY_H - jawSq * 0.022 + (isOval ? 0.04 : 0)],
        ];

    const bodyCurve = new THREE.CatmullRomCurve3(
      ctrlPts.map(([r, y]) => new THREE.Vector3(r, y, 0)),
      false,
      'centripetal',
    );
    this.outlineSamplePts = bodyCurve.getSpacedPoints(360);
    const profile = bodyCurve
      .getSpacedPoints(48)
      .map((q) => new THREE.Vector2(Math.max(0, q.x), q.y));
    profile[0].x = 0;
    profile[profile.length - 1].x = 0;

    const nextBodyGeo = new THREE.LatheGeometry(profile, 56);
    const bPos = nextBodyGeo.attributes.position;
    for (let i = 0; i < bPos.count; i++) {
      let x = bPos.getX(i);
      const y = bPos.getY(i);
      let z = bPos.getZ(i);
      if (jawSq > 0.02) {
        const headMask = smoothstep(1.24, 1.46, y) * (1 - smoothstep(1.90, 1.97, y));
        const sq = jawSq * headMask;
        if (sq > 0.005) {
          const r = Math.hypot(x, z);
          if (r > 1e-5) {
            const cx = Math.abs(x / r);
            const cz = Math.abs(z / r);
            const n = mix(2.0, 4.4, sq);
            const k = 1 / Math.pow(Math.pow(cx, n) + Math.pow(cz, n), 1 / n);
            x *= mix(1.0, k, 0.85);
            z *= mix(1.0, k, 0.72);
          }
        }
      }
      bPos.setXYZ(i, x, y, z * Z_SCALE);
    }
    nextBodyGeo.computeVertexNormals();
    nextBodyGeo.setAttribute('rest', nextBodyGeo.attributes.position.clone());
    return nextBodyGeo;
  }
  makePlushPawGeo(): THREE.SphereGeometry {
    const g = new THREE.SphereGeometry(1, 18, 12);
    const q = g.attributes.position;
    for (let i = 0; i < q.count; i++) {
      const x = q.getX(i);
      const y = q.getY(i);
      const z = q.getZ(i);
      q.setXYZ(i, x * (1 + 0.10 * z), y < 0 ? y * 0.48 : y, z);
    }
    g.computeVertexNormals();
    return g;
  }

  /** Exact piecewise-linear radius of our continuous KuroCat Lathe profile at body-local height y ∈ [0, BODY_H]. */
  radiusAtY(y: number): number {
    const cy = clamp(y, 0, BODY_H);
    const pts = this.outlineSamplePts;
    for (let i = 0; i < pts.length - 1; i++) {
      const a = pts[i];
      const b = pts[i + 1];
      if ((cy >= a.y && cy <= b.y) || (cy <= a.y && cy >= b.y)) {
        const span = b.y - a.y;
        const t = Math.abs(span) > 1e-6 ? clamp((cy - a.y) / span, 0, 1) : 0;
        return mix(a.x, b.x, t);
      }
    }
    return pts[pts.length - 1].x;
  }

  buildNoseGeometry(shape: CatContourResolved['noseShape'], scale: number): THREE.BufferGeometry {
    const sc = Math.max(0.45, Math.min(1.9, scale));
    const s = new THREE.Shape();
    if (shape === 'round') {
      s.absellipse(0, 0, 0.042 * sc, 0.032 * sc, 0, Math.PI * 2, false, 0);
    } else if (shape === 'wide') {
      s.moveTo(-0.060 * sc, 0.014 * sc);
      s.quadraticCurveTo(0, 0.028 * sc, 0.060 * sc, 0.014 * sc);
      s.quadraticCurveTo(0.054 * sc, -0.022 * sc, 0, -0.030 * sc);
      s.quadraticCurveTo(-0.054 * sc, -0.022 * sc, -0.060 * sc, 0.014 * sc);
    } else if (shape === 'small') {
      s.absellipse(0, 0, 0.025 * sc, 0.019 * sc, 0, Math.PI * 2, false, 0);
    } else {
      s.moveTo(-0.040 * sc, 0.011 * sc);
      s.quadraticCurveTo(0, 0.023 * sc, 0.040 * sc, 0.011 * sc);
      s.quadraticCurveTo(0.044 * sc, 0.003 * sc, 0.011 * sc, -0.022 * sc);
      s.quadraticCurveTo(0, -0.028 * sc, -0.011 * sc, -0.022 * sc);
      s.quadraticCurveTo(-0.044 * sc, 0.003 * sc, -0.040 * sc, 0.011 * sc);
    }
    return new THREE.ShapeGeometry(s, 10);
  }

  updateMouthTube(
    shape: CatContourResolved['mouthShape'],
    scale: number,
    noseY: number,
    offsetY: number,
  ): void {
    const sc = Math.max(0.5, Math.min(1.8, scale));
    const baseY = noseY - 0.032 - offsetY * 0.048;
    const halfW = 0.064 * sc;
    const thick = 0.0050 * Math.max(0.8, Math.sqrt(sc));
    if (shape === 'smile') {
      this.mouthTube.update(
        (t, out) => {
          const x = mix(-halfW * 1.05, halfW * 1.05, t);
          const y = baseY + 0.006 - 0.034 * sc * Math.sin(t * Math.PI);
          out.set(x, y, this.surfaceZ(x, y) + 0.024);
        },
        () => thick,
      );
    } else if (shape === 'flat') {
      this.mouthTube.update(
        (t, out) => {
          const x = mix(-halfW * 0.95, halfW * 0.95, t);
          const y = baseY - 0.008 + 0.004 * Math.sin(t * Math.PI);
          out.set(x, y, this.surfaceZ(x, y) + 0.024);
        },
        () => thick,
      );
    } else {
      this.mouthTube.update(
        (t, out) => {
          const x = mix(-halfW, halfW, t);
          const y = baseY - 0.020 * sc * Math.sin((Math.abs(x) / Math.max(0.01, halfW)) * Math.PI);
          out.set(x, y, this.surfaceZ(x, y) + 0.024);
        },
        () => thick,
      );
    }
  }

  buildEyebrowsGeometry(contour: CatContourResolved): THREE.BufferGeometry {
    if (contour.eyebrowStyle === 'none') return new THREE.BufferGeometry();
    const geos: Array<{ geo: THREE.BufferGeometry }> = [];
    const eScale = contour.eyeScale;
    const eAspect = contour.eyeAspect;
    const lyEye = 0.105 - contour.eyeOffsetY * 0.085;
    const isAngry = contour.eyebrowStyle === 'angry';
    const browY = lyEye + 0.136 * eScale * eAspect + (isAngry ? 0.032 : 0.056);
    const span = (isAngry ? 0.105 : 0.095) * Math.max(0.75, eScale);
    for (const s of [-1, 1] as const) {
      const lx = s * 0.232 * contour.eyeSpacing;
      const tube = new TaperTube3D(12, 5, this.eyebrowMat, 13);
      if (contour.eyebrowStyle === 'thick') {
        // Shiba / Husky adorable oval dot brow
        tube.update(
          (t, out) => {
            const x = lx + s * mix(-0.040, 0.026, t) * eScale;
            const y = browY + 0.010 * Math.sin(t * Math.PI) + s * (t - 0.5) * 0.012;
            out.set(x, y, this.surfaceZ(x, y) + 0.028);
          },
          (t) => (0.014 + 0.015 * Math.sin(t * Math.PI)) * Math.max(0.75, eScale),
        );
      } else if (contour.eyebrowStyle === 'angry') {
        tube.update(
          (t, out) => {
            const x = lx + s * mix(-span, span, t);
            const y = browY + mix(-0.028, 0.032, t);
            out.set(x, y, this.surfaceZ(x, y) + 0.028);
          },
          (t) => 0.011 + 0.005 * Math.sin(t * Math.PI),
        );
      } else if (contour.eyebrowStyle === 'worried') {
        tube.update(
          (t, out) => {
            const x = lx + s * mix(-span, span, t);
            const y = browY + mix(0.028, -0.028, t) + 0.008 * Math.sin(t * Math.PI);
            out.set(x, y, this.surfaceZ(x, y) + 0.028);
          },
          (t) => 0.009 + 0.004 * Math.sin(t * Math.PI),
        );
      } else {
        tube.update(
          (t, out) => {
            const x = lx + s * mix(-span, span, t);
            const y = browY - 0.008 + 0.028 * Math.sin(t * Math.PI);
            out.set(x, y, this.surfaceZ(x, y) + 0.028);
          },
          (t) => 0.008 + 0.003 * Math.sin(t * Math.PI),
        );
      }
      geos.push({ geo: tube.mesh.geometry });
    }
    const merged = mergeStaticGeometries(geos);
    for (const item of geos) item.geo.dispose();
    return merged;
  }

  buildEarGeometry(shape: CatEarShape): THREE.BufferGeometry {
    let earPts: Array<[number, number]>;
    switch (shape) {
      case 'round':
        // Semicircular tiger / panda / bear rounded ear
        earPts = [
          [0.16, -0.04],
          [0.21, 0.02],
          [0.22, 0.09],
          [0.20, 0.16],
          [0.155, 0.215],
          [0.09, 0.252],
          [0.032, 0.268],
          [0.0, 0.272],
        ];
        break;
      case 'tall':
        // Tall pointed fox / bunny / corgi ear
        earPts = [
          [0.19, -0.05],
          [0.18, 0.06],
          [0.155, 0.18],
          [0.12, 0.30],
          [0.072, 0.40],
          [0.032, 0.455],
          [0.010, 0.472],
          [0.0, 0.478],
        ];
        break;
      case 'small':
        // Compact perky Tibetan fox / sea otter ear
        earPts = [
          [0.18, -0.04],
          [0.165, 0.03],
          [0.14, 0.10],
          [0.105, 0.165],
          [0.062, 0.215],
          [0.026, 0.242],
          [0.0, 0.250],
        ];
        break;
      case 'wide':
        // Broad flared fennec / caracal ear
        earPts = [
          [0.28, -0.05],
          [0.26, 0.04],
          [0.22, 0.14],
          [0.165, 0.24],
          [0.098, 0.32],
          [0.040, 0.365],
          [0.012, 0.380],
          [0.0, 0.386],
        ];
        break;
      case 'folded':
        // Full normal cat ear folded smoothly forward & downward over the upper temple (Scottish Fold)
        earPts = [
          [0.23, -0.05],
          [0.22, 0.03],
          [0.20, 0.11],
          [0.165, 0.19],
          [0.112, 0.26],
          [0.052, 0.315],
          [0.016, 0.342],
          [0.0, 0.350],
        ];
        break;
      case 'floppy':
        // Plush hanging puppy / lop-bunny ear flap (soft fold crown draping generously alongside cheek!)
        earPts = [
          [0.08, 0.08],
          [0.145, 0.02],
          [0.185, -0.08],
          [0.210, -0.22],
          [0.205, -0.36],
          [0.160, -0.47],
          [0.085, -0.53],
          [0.0, -0.55],
        ];
        break;
      default:
        earPts = [
          [0.23, -0.05],
          [0.21, 0.03],
          [0.18, 0.12],
          [0.135, 0.21],
          [0.082, 0.28],
          [0.036, 0.322],
          [0.012, 0.336],
          [0.0, 0.340],
        ];
        break;
    }
    const earSplinePts = [
      new THREE.Vector2(0, earPts[0][1]),
      ...earPts.map(([r, y]) => new THREE.Vector2(r, y)),
    ];
    const geo = new THREE.LatheGeometry(new THREE.SplineCurve(earSplinePts).getSpacedPoints(24), 26);
    if (shape === 'folded') {
      // Preserve pre-fold coordinates in `rest` so outer fur, ear tip darkening & uploaded textures map anatomically from root -> crease -> folded tip!
      geo.setAttribute('rest', geo.attributes.position.clone());
      const pos = geo.attributes.position;
      const steps = 24;
      for (let i = 0; i < pos.count; i++) {
        const x = pos.getX(i);
        const y = pos.getY(i);
        const z = pos.getZ(i);
        let cy = -0.05;
        let cz = 0;
        let angEnd = 0;
        if (y > -0.05) {
          const ds = (y - -0.05) / steps;
          for (let k = 0; k < steps; k++) {
            const sk = -0.05 + (k + 0.5) * ds;
            const ang = 2.40 * smoothstep(0.02, 0.16, sk);
            cy += Math.cos(ang) * ds;
            cz += Math.sin(ang) * ds * 1.24;
          }
          angEnd = 2.40 * smoothstep(0.02, 0.16, y);
        }
        // Keep crease slim (zero self-intersection) and folded triangular ear flap softly plush
        const tScale = mix(0.32, 0.42, smoothstep(0.16, 0.30, y));
        const t = z * tScale;
        const ny = cy - Math.sin(angEnd) * t;
        const nz = cz + Math.cos(angEnd) * t;
        pos.setXYZ(i, x, ny, nz);
      }
      geo.computeVertexNormals();
      return geo;
    } else if (shape === 'floppy') {
      const pos = geo.attributes.position;
      for (let i = 0; i < pos.count; i++) {
        const x = pos.getX(i);
        const y = pos.getY(i);
        const z = pos.getZ(i);
        const droopU = smoothstep(0.06, -0.54, y);
        pos.setXYZ(i, x, y, z * 0.82 + droopU * 0.13);
      }
      geo.computeVertexNormals();
    }
    geo.setAttribute('rest', geo.attributes.position.clone());
    return geo;
  }

  buildWhiskersGeometry(): THREE.BufferGeometry {
    const hw = this.currentContour.headWidth;
    const wLen = this.currentContour.whiskerLength;
    if (wLen <= 0.01) return new THREE.BufferGeometry();
    const xBase = 0.38 * mix(1.0, hw, 0.55);
    const whiskerGeos: Array<{ geo: THREE.BufferGeometry }> = [];
    for (const s of [-1, 1] as const) {
      for (let i = 0; i < 3; i++) {
        const tube = new TaperTube3D(8, 4, this.whiskerMat, 12);
        const y0 = -0.085 - i * 0.048;
        const x0 = s * xBase;
        const z0 = this.surfaceZ(x0, y0) + 0.012;
        const a = new THREE.Vector3(x0, y0, z0);
        const c = new THREE.Vector3(s * (xBase + 0.10 * wLen), y0 - (0.008 + i * 0.006) * wLen, z0 - 0.03 * wLen);
        const b = new THREE.Vector3(s * (xBase + 0.20 * wLen), y0 - (0.022 + i * 0.016) * wLen, z0 - 0.09 * wLen);
        tube.update(
          (t, out) => {
            const u = 1 - t;
            out.set(
              u * u * a.x + 2 * u * t * c.x + t * t * b.x,
              u * u * a.y + 2 * u * t * c.y + t * t * b.y,
              u * u * a.z + 2 * u * t * c.z + t * t * b.z,
            );
          },
          (t) => 0.0042 * (1 - 0.35 * t),
        );
        whiskerGeos.push({ geo: tube.mesh.geometry });
      }
    }
    const merged = mergeStaticGeometries(whiskerGeos);
    for (const w of whiskerGeos) w.geo.dispose();
    return merged;
  }

  tailRadiusAt(u: number): number {
    if (this.tailStyle === 'plume') {
      const swell = smoothstep(0.0, 0.62, u);
      const tipTaper = 1.0 - 0.24 * smoothstep(0.66, 1.0, u);
      return mix(0.080, 0.156, swell) * tipTaper;
    }
    const plushBoost = this.plushFurConfig ? Math.max(0, Math.min(1, this.plushFurConfig.amount)) * 0.28 : 0;
    const fluffyMul = (this.tailFluffy ? 1.28 : 1.0) + plushBoost;
    return mix(0.092, 0.078, u) * fluffyMul * (1 + 0.06 * Math.sin(u * Math.PI));
  }

  buildYuumiCheekTuftsGeometry(hw: number): THREE.BufferGeometry {
    const parts: Array<{ geo: THREE.BufferGeometry; matrix: THREE.Matrix4 }> = [];
    const buildSingleTuft = (
      side: -1 | 1,
      curvePts: Array<[number, number, number]>,
      ryBase: number,
      rzBase: number,
    ): THREE.BufferGeometry => {
      const curve = new THREE.CatmullRomCurve3(
        curvePts.map(([x, y, z]) => new THREE.Vector3(side * x, y, z)),
        false,
        'centripetal',
      );
      const rings = 9;
      const radial = 12;
      const positions: number[] = [];
      const indices: number[] = [];
      const p = new THREE.Vector3();
      const tangent = new THREE.Vector3();
      const upRef = new THREE.Vector3(0, 1, 0);
      const binorm = new THREE.Vector3();
      const normY = new THREE.Vector3();

      for (let i = 0; i <= rings; i++) {
        const u = i / rings;
        curve.getPoint(u, p);
        curve.getTangent(u, tangent).normalize();
        binorm.crossVectors(tangent, upRef);
        if (binorm.lengthSq() < 1e-4) binorm.set(0, 0, 1);
        else binorm.normalize();
        normY.crossVectors(binorm, tangent).normalize();

        const taper = Math.pow(Math.max(0.02, 1.0 - u), 0.78) * (1.0 + 0.12 * Math.sin(u * Math.PI));
        const ry = u === 1 ? 0.008 : ryBase * taper;
        const rz = u === 1 ? 0.007 : rzBase * taper;

        for (let j = 0; j < radial; j++) {
          const a = (j / radial) * Math.PI * 2;
          const cy = Math.cos(a) * ry;
          const cz = Math.sin(a) * rz;
          positions.push(
            p.x + normY.x * cy + binorm.x * cz,
            p.y + normY.y * cy + binorm.y * cz,
            p.z + normY.z * cy + binorm.z * cz,
          );
        }
      }

      for (let i = 0; i < rings; i++) {
        for (let j = 0; j < radial; j++) {
          const jNext = (j + 1) % radial;
          const a = i * radial + j;
          const b = i * radial + jNext;
          const c = (i + 1) * radial + j;
          const d = (i + 1) * radial + jNext;
          indices.push(a, b, c, b, d, c);
        }
      }
      const tipCenterIdx = positions.length / 3;
      const tipPt = curve.getPoint(1);
      positions.push(tipPt.x + side * 0.005, tipPt.y, tipPt.z);
      const lastRingStart = rings * radial;
      for (let j = 0; j < radial; j++) {
        const jNext = (j + 1) % radial;
        indices.push(lastRingStart + j, lastRingStart + jNext, tipCenterIdx);
      }

      const geo = new THREE.BufferGeometry();
      geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
      geo.setIndex(indices);
      geo.computeVertexNormals();
      return geo;
    };

    const ident = new THREE.Matrix4();
    for (const s of [-1, 1] as const) {
      parts.push({
        geo: buildSingleTuft(
          s,
          [
            [0.54 * hw, -0.015, 0.036],
            [0.68 * hw, -0.022, 0.030],
            [0.77 * hw, -0.032, 0.018],
          ],
          0.072,
          0.068,
        ),
        matrix: ident,
      });
      parts.push({
        geo: buildSingleTuft(
          s,
          [
            [0.55 * hw, -0.078, 0.036],
            [0.70 * hw, -0.092, 0.028],
            [0.80 * hw, -0.106, 0.016],
          ],
          0.080,
          0.074,
        ),
        matrix: ident,
      });
      parts.push({
        geo: buildSingleTuft(
          s,
          [
            [0.50 * hw, -0.142, 0.030],
            [0.64 * hw, -0.158, 0.022],
            [0.73 * hw, -0.172, 0.012],
          ],
          0.066,
          0.062,
        ),
        matrix: ident,
      });
    }

    const merged = mergeStaticGeometries(parts);
    for (const part of parts) part.geo.dispose();

    const posAttr = merged.attributes.position;
    const restArr = new Float32Array(posAttr.count * 3);
    for (let i = 0; i < posAttr.count; i++) {
      restArr[i * 3] = posAttr.getX(i);
      restArr[i * 3 + 1] = posAttr.getY(i) + HEAD_CY;
      restArr[i * 3 + 2] = posAttr.getZ(i);
    }
    merged.setAttribute('rest', new THREE.BufferAttribute(restArr, 3));
    return merged;
  }

  buildYuumiNeckRuffGeometry(hw: number, chubby: number): THREE.BufferGeometry {
    const parts: Array<{ geo: THREE.BufferGeometry; matrix: THREE.Matrix4 }> = [];
    const baseR = 0.50 * mix(chubby, hw, 0.35);

    const buildPetal = (
      angleRad: number,
      dropLen: number,
      flareOut: number,
      widthX: number,
      thickZ: number,
      yStart: number,
    ): THREE.BufferGeometry => {
      const sinA = Math.sin(angleRad);
      const cosA = Math.cos(angleRad);
      const r0 = baseR * 0.88;
      const r1 = baseR + flareOut * 0.58;
      const r2 = baseR + flareOut;
      const curve = new THREE.CatmullRomCurve3([
        new THREE.Vector3(sinA * r0, yStart, cosA * r0 * Z_SCALE),
        new THREE.Vector3(sinA * r1, yStart - dropLen * 0.45, cosA * r1 * Z_SCALE),
        new THREE.Vector3(sinA * r2, yStart - dropLen, cosA * r2 * Z_SCALE),
      ]);

      const rings = 7;
      const radial = 10;
      const positions: number[] = [];
      const indices: number[] = [];
      const p = new THREE.Vector3();
      const tangent = new THREE.Vector3();
      const radialOut = new THREE.Vector3(sinA, 0.15, cosA * Z_SCALE).normalize();
      const sideVec = new THREE.Vector3();
      const outVec = new THREE.Vector3();

      for (let i = 0; i <= rings; i++) {
        const u = i / rings;
        curve.getPoint(u, p);
        curve.getTangent(u, tangent).normalize();
        sideVec.crossVectors(radialOut, tangent);
        if (sideVec.lengthSq() < 1e-4) sideVec.set(1, 0, 0);
        else sideVec.normalize();
        outVec.crossVectors(tangent, sideVec).normalize();

        const widthProfile = Math.sin(clamp(u * 0.88 + 0.12, 0, 1) * Math.PI) * Math.pow(1 - u * 0.72, 0.55);
        const rx = u === 1 ? 0.008 : Math.max(0.012, widthX * widthProfile);
        const rz = u === 1 ? 0.006 : Math.max(0.008, thickZ * (1 - u * 0.68));

        for (let j = 0; j < radial; j++) {
          const a = (j / radial) * Math.PI * 2;
          const sx = Math.cos(a) * rx;
          const sz = Math.sin(a) * rz;
          positions.push(
            p.x + sideVec.x * sx + outVec.x * sz,
            p.y + sideVec.y * sx + outVec.y * sz,
            p.z + sideVec.z * sx + outVec.z * sz,
          );
        }
      }

      for (let i = 0; i < rings; i++) {
        for (let j = 0; j < radial; j++) {
          const jNext = (j + 1) % radial;
          const a = i * radial + j;
          const b = i * radial + jNext;
          const c = (i + 1) * radial + j;
          const d = (i + 1) * radial + jNext;
          indices.push(a, b, c, b, d, c);
        }
      }
      const tipIdx = positions.length / 3;
      const tipPt = curve.getPoint(1);
      positions.push(tipPt.x, tipPt.y - 0.008, tipPt.z);
      const lastRing = rings * radial;
      for (let j = 0; j < radial; j++) {
        const jNext = (j + 1) % radial;
        indices.push(lastRing + j, lastRing + jNext, tipIdx);
      }

      const geo = new THREE.BufferGeometry();
      geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
      geo.setIndex(indices);
      geo.computeVertexNormals();
      return geo;
    };

    const ident = new THREE.Matrix4();
    const count = 11;
    for (let i = 0; i < count; i++) {
      const t = (i / (count - 1)) * 2 - 1;
      const ang = t * 1.95;
      const centerBoost = Math.cos(t * Math.PI * 0.5);
      const alt = i % 2 === 0 ? 1.0 : 0.86;
      const drop = (0.14 + 0.14 * centerBoost) * alt;
      const flare = 0.13 + 0.08 * centerBoost;
      const w = 0.088 + 0.036 * centerBoost;
      parts.push({
        geo: buildPetal(ang, drop, flare, w, 0.052, 0.04 + (i % 2) * 0.015),
        matrix: ident,
      });
    }
    const upperCount = 7;
    for (let i = 0; i < upperCount; i++) {
      const t = (i / (upperCount - 1)) * 2 - 1;
      const ang = t * 1.32;
      const centerBoost = Math.cos(t * Math.PI * 0.5);
      parts.push({
        geo: buildPetal(ang, 0.12 + 0.08 * centerBoost, 0.15 + 0.06 * centerBoost, 0.075, 0.044, 0.07),
        matrix: ident,
      });
    }

    const merged = mergeStaticGeometries(parts);
    for (const part of parts) part.geo.dispose();

    const posAttr = merged.attributes.position;
    const restArr = new Float32Array(posAttr.count * 3);
    for (let i = 0; i < posAttr.count; i++) {
      restArr[i * 3] = posAttr.getX(i) * 0.35;
      restArr[i * 3 + 1] = clamp(posAttr.getY(i) + 1.20, 0.85, 1.22);
      restArr[i * 3 + 2] = Math.max(0.38, Math.abs(posAttr.getZ(i)) + 0.32);
    }
    merged.setAttribute('rest', new THREE.BufferAttribute(restArr, 3));
    return merged;
  }

  surfaceZ(x: number, y: number): number {
    const ly = HEAD_CY + y;
    const R = Math.max(0.05, this.radiusAtY(ly));
    const ux = clamp(x / R, -0.985, 0.985);
    const jawSq = this.currentContour.jawSquareness;
    if (jawSq > 0.02) {
      const headMask = smoothstep(1.24, 1.46, ly) * (1 - smoothstep(1.90, 1.97, ly));
      const sq = jawSq * headMask;
      if (sq > 0.005) {
        const n = mix(2.0, 4.4, sq);
        const uz = Math.pow(Math.max(0, 1 - Math.pow(Math.abs(ux), n)), 1 / n);
        return R * Z_SCALE * uz;
      }
    }
    return R * Z_SCALE * Math.sqrt(Math.max(0, 1 - ux * ux));
  }

  makeCurvedFacePatchGeo(
    cx: number,
    cy: number,
    rx: number,
    ry: number,
    zOffset: number,
    segs = 16,
  ): THREE.PlaneGeometry {
    const geo = new THREE.PlaneGeometry(2, 2, segs, segs);
    const pos = geo.attributes.position;
    for (let i = 0; i < pos.count; i++) {
      const u = pos.getX(i);
      const v = pos.getY(i);
      const x = cx + u * rx;
      const y = cy + v * ry;
      pos.setXYZ(i, x, y, this.surfaceZ(x, y) + zOffset);
    }
    geo.computeVertexNormals();
    geo.computeBoundingSphere();
    return geo;
  }

}
