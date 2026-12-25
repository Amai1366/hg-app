// SPDX-License-Identifier: MIT
// Copyright (c) 2026 KuroCat Contributors
// Extracted from qianyiai/KuroCat commit 1129f5989c2c2265a78727ef3dec11b15df46c30; see KuroCat-LICENSE.txt.
import * as THREE from 'three';
export const clamp = (v: number, a: number, b: number): number => Math.max(a, Math.min(b, v));
export const mix = (a: number, b: number, t: number): number => a + (b - a) * t;
export const smoothstep = (a: number, b: number, x: number): number => {
  const t = clamp((x - a) / (b - a), 0, 1);
  return t * t * (3 - 2 * t);
};

export function mergeStaticGeometries(
  parts: Array<{ geo: THREE.BufferGeometry; matrix?: THREE.Matrix4; color?: string }>,
): THREE.BufferGeometry {
  let totalVerts = 0;
  let totalIndices = 0;
  let hasColor = false;

  const prepared = parts.map(({ geo, matrix, color }) => {
    const g = geo.clone();
    if (matrix) g.applyMatrix4(matrix);
    if (!g.attributes.normal) g.computeVertexNormals();
    if (color !== undefined) hasColor = true;
    const pos = g.attributes.position;
    const idx = g.getIndex();
    totalVerts += pos.count;
    totalIndices += idx ? idx.count : pos.count;
    return { g, color };
  });

  const positions = new Float32Array(totalVerts * 3);
  const normals = new Float32Array(totalVerts * 3);
  const colors = hasColor ? new Float32Array(totalVerts * 3) : null;
  const indices = totalVerts > 65535 ? new Uint32Array(totalIndices) : new Uint16Array(totalIndices);
  const tmpCol = new THREE.Color();

  let vOffset = 0;
  let iOffset = 0;
  for (const { g, color } of prepared) {
    const pos = g.attributes.position;
    const nrm = g.attributes.normal;
    const count = pos.count;
    for (let i = 0; i < count; i++) {
      const dst = (vOffset + i) * 3;
      positions[dst] = pos.getX(i);
      positions[dst + 1] = pos.getY(i);
      positions[dst + 2] = pos.getZ(i);
      normals[dst] = nrm.getX(i);
      normals[dst + 1] = nrm.getY(i);
      normals[dst + 2] = nrm.getZ(i);
    }
    if (colors) {
      tmpCol.set(color ?? '#ffffff');
      for (let i = 0; i < count; i++) {
        const dst = (vOffset + i) * 3;
        colors[dst] = tmpCol.r;
        colors[dst + 1] = tmpCol.g;
        colors[dst + 2] = tmpCol.b;
      }
    }
    const idx = g.getIndex();
    if (idx) {
      for (let i = 0; i < idx.count; i++) {
        indices[iOffset++] = idx.getX(i) + vOffset;
      }
    } else {
      for (let i = 0; i < count; i++) {
        indices[iOffset++] = vOffset + i;
      }
    }
    vOffset += count;
    g.dispose();
  }

  const merged = new THREE.BufferGeometry();
  merged.setAttribute('position', new THREE.BufferAttribute(positions, 3));
  merged.setAttribute('normal', new THREE.BufferAttribute(normals, 3));
  if (colors) {
    merged.setAttribute('color', new THREE.BufferAttribute(colors, 3));
  }
  merged.setIndex(new THREE.BufferAttribute(indices, 1));
  return merged;
}

export class TaperTube3D {
  public readonly mesh: THREE.Mesh;
  private readonly n: number;
  private readonly m: number;
  private readonly pts: THREE.Vector3[];
  private readonly cosTable: Float32Array;
  private readonly sinTable: Float32Array;
  private readonly T = new THREE.Vector3();
  private readonly N = new THREE.Vector3();
  private readonly B = new THREE.Vector3();
  private readonly tmp = new THREE.Vector3();

  constructor(segments: number, radial: number, material: THREE.Material, renderOrder = 0) {
    this.n = segments;
    this.m = radial;
    this.cosTable = new Float32Array(radial);
    this.sinTable = new Float32Array(radial);
    for (let j = 0; j < radial; j++) {
      const a = (j / radial) * Math.PI * 2;
      this.cosTable[j] = Math.cos(a);
      this.sinTable[j] = Math.sin(a);
    }

    const geo = new THREE.BufferGeometry();
    const count = (segments + 1) * radial;
    geo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(count * 3), 3));
    geo.setAttribute('normal', new THREE.BufferAttribute(new Float32Array(count * 3), 3));
    geo.setAttribute(
      'along',
      new THREE.BufferAttribute(
        Float32Array.from({ length: count }, (_, k) => Math.floor(k / radial) / segments),
        1,
      ),
    );
    const index: number[] = [];
    for (let i = 0; i < segments; i++) {
      for (let j = 0; j < radial; j++) {
        const a = i * radial + j;
        const b = i * radial + ((j + 1) % radial);
        const c = a + radial;
        const d = b + radial;
        index.push(a, b, c, b, d, c);
      }
    }
    geo.setIndex(index);
    this.mesh = new THREE.Mesh(geo, material);
    this.mesh.renderOrder = renderOrder;
    this.mesh.frustumCulled = false;
    this.pts = Array.from({ length: segments + 1 }, () => new THREE.Vector3());
  }

  public update(
    point: (t: number, out: THREE.Vector3) => void,
    radius: (t: number) => number,
    grow: number | ((t: number) => number) = 0,
  ): void {
    const { n, m, pts, cosTable, sinTable, T, N, B, tmp } = this;
    for (let i = 0; i <= n; i++) point(i / n, pts[i]);
    const pos = this.mesh.geometry.attributes.position.array as Float32Array;
    const nrm = this.mesh.geometry.attributes.normal.array as Float32Array;
    const isGrowFn = typeof grow === 'function';
    for (let i = 0; i <= n; i++) {
      T.subVectors(pts[Math.min(n, i + 1)], pts[Math.max(0, i - 1)]).normalize();
      if (i === 0) {
        tmp.set(0, 1, 0);
        if (Math.abs(T.dot(tmp)) > 0.9) tmp.set(1, 0, 0);
        N.crossVectors(T, tmp).normalize();
      } else {
        B.crossVectors(N, T);
        N.crossVectors(T, B).normalize();
      }
      B.crossVectors(T, N).normalize();
      const u = i / n;
      const gVal = isGrowFn ? (grow as (t: number) => number)(u) : (grow as number);
      const r = Math.max(0.0008, radius(u) + gVal);
      const px = pts[i].x;
      const py = pts[i].y;
      const pz = pts[i].z;
      const nx = N.x;
      const ny = N.y;
      const nz = N.z;
      const bx = B.x;
      const by = B.y;
      const bz = B.z;
      for (let j = 0; j < m; j++) {
        const ca = cosTable[j];
        const sa = sinTable[j];
        const c = ca * r;
        const s = sa * r;
        const k = (i * m + j) * 3;
        pos[k] = px + nx * c + bx * s;
        pos[k + 1] = py + ny * c + by * s;
        pos[k + 2] = pz + nz * c + bz * s;
        nrm[k] = nx * ca + bx * sa;
        nrm[k + 1] = ny * ca + by * sa;
        nrm[k + 2] = nz * ca + bz * sa;
      }
    }
    this.mesh.geometry.attributes.position.needsUpdate = true;
    this.mesh.geometry.attributes.normal.needsUpdate = true;
  }
}

interface SimpleLimb3D {
  fill: TaperTube3D;
  caps: THREE.Mesh[];
  update(point: (t: number, out: THREE.Vector3) => void, radius: (t: number) => number): void;
}

/**
 * Limb end caps are plain spheres, so they carry no `along` attribute and the fur shader reads
 * them as along=0 (limb root). Bake the correct value per instance so tail/arm tips keep their
 * tip colour while still allowing clean per-instance GPU disposal.
 */
export function createCapGeometry(along: number): THREE.SphereGeometry {
  const geo = new THREE.SphereGeometry(1, 10, 8);
  const count = geo.attributes.position.count;
  geo.setAttribute('along', new THREE.BufferAttribute(new Float32Array(count).fill(along), 1));
  return geo;
}

export function createCleanLimb(
  parent: THREE.Object3D,
  opts: {
    segments: number;
    radial: number;
    fill: THREE.Material;
    capGeoStart: THREE.BufferGeometry;
    capGeoEnd: THREE.BufferGeometry;
    order?: number;
    capStart?: boolean;
    capEnd?: boolean;
  },
): SimpleLimb3D {
  const order = opts.order ?? 0;
  const fill = new TaperTube3D(opts.segments, opts.radial, opts.fill, order);
  parent.add(fill.mesh);

  const caps: THREE.Mesh[] = [];
  const capTs: number[] = [];
  if (opts.capStart !== false) capTs.push(0);
  if (opts.capEnd !== false) capTs.push(1);
  for (let i = 0; i < capTs.length; i++) {
    const cap = new THREE.Mesh(capTs[i] >= 1 ? opts.capGeoEnd : opts.capGeoStart, opts.fill);
    cap.renderOrder = order;
    parent.add(cap);
    caps.push(cap);
  }
  const tmp = new THREE.Vector3();

  return {
    fill,
    caps,
    update(point, radius) {
      fill.update(point, radius);
      capTs.forEach((t, idx) => {
        point(t, tmp);
        const r = Math.max(0.002, radius(t));
        caps[idx].position.copy(tmp);
        caps[idx].scale.setScalar(r);
      });
    },
  };
}

