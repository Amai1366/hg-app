// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class CampusPetKind { CAT, RABBIT, BEAR }
internal enum class CampusPetMotion { IDLE, PET, GREET, THINK, HAPPY }
internal const val PET_FRAME_SIZE = 144
internal const val IDLE_FRAMES = 48
internal const val ACTION_FRAMES = 18

/**
 * A small software 3D renderer built out of real ellipsoids and tapered ear volumes.
 * Rays are cast from a perspective camera into rotated model-space solids; the
 * surface intersection writes depth, then lit material color. Limbs occlude each
 * other correctly even when the head turns or a paw waves. There are no sprites,
 * outlines, mesh dependencies, GL surfaces or prerecorded 2D animations.
 */
internal object CampusPetRenderer {
    private const val CAMERA_Z = 5.3f
    private const val FOCAL = PET_FRAME_SIZE * 1.92f
    private const val CX = PET_FRAME_SIZE * 0.5f
    private const val CY = PET_FRAME_SIZE * 0.52f
    private val origin = V(0f, 0f, CAMERA_Z)
    private val light = V(-.48f, .76f, .60f).normalized()
    private val fill = V(.72f, .28f, .65f).normalized()
    private val half = (light + V(0f, 0f, 1f)).normalized()
    private val xRays = FloatArray(PET_FRAME_SIZE) { (it + .5f - CX) / FOCAL }
    private val yRays = FloatArray(PET_FRAME_SIZE) { (CY - it - .5f) / FOCAL }

    fun render(kind: CampusPetKind, motion: CampusPetMotion, frame: Int): IntArray {
        val looping = motion == CampusPetMotion.IDLE || motion == CampusPetMotion.THINK
        val frameIndex = frame.coerceIn(0, if (looping) IDLE_FRAMES - 1 else ACTION_FRAMES - 1)
        val t = frameIndex / (if (looping) IDLE_FRAMES.toFloat() else (ACTION_FRAMES - 1).toFloat())
        val cycle = (t * 2 * PI).toFloat()
        val pulse = if (looping) 0f else sin((t * PI).toFloat()).coerceAtLeast(0f)
        val hop = if (motion == CampusPetMotion.HAPPY) .28f * pulse else if (motion == CampusPetMotion.GREET) .045f * pulse else 0f
        val yaw = -.14f + if (looping) .055f * sin(cycle) else .19f * pulse
        val tilt = when (motion) {
            CampusPetMotion.PET -> -.16f * pulse
            CampusPetMotion.THINK -> .12f + .025f * sin(cycle)
            CampusPetMotion.HAPPY -> .08f * sin(cycle)
            else -> .018f * sin(cycle)
        }
        val breathe = 1f + .021f * sin(cycle)
        val blink = when {
            motion == CampusPetMotion.PET || motion == CampusPetMotion.HAPPY ->
                1f - .90f * pulse
            looping && frameIndex in 34..36 -> if (frameIndex == 35) .13f else .42f
            else -> 1f
        }
        val pose = Pose(kind, motion, cycle, pulse, hop, yaw, tilt, breathe, blink)
        val pixels = IntArray(PET_FRAME_SIZE * PET_FRAME_SIZE)
        val depths = FloatArray(pixels.size) { Float.POSITIVE_INFINITY }
        groundShadow(pixels, pose)
        // Draw-back/front order is just a performance optimization; the depth buffer
        // independently decides each pixel, including intersections among solids.
        pose.parts.sortedBy { it.center.z }.forEach { raster(it, pixels, depths) }
        return pixels
    }

    /** Model coordinates are in small figurine units, with y up and z towards the viewer. */
    private class Pose(
        val kind: CampusPetKind,
        val motion: CampusPetMotion,
        val cycle: Float,
        val pulse: Float,
        val hop: Float,
        yaw: Float,
        tilt: Float,
        breathe: Float,
        blink: Float,
    ) {
        val parts = ArrayList<Part>(42)
        val pivot = V(0f, if (kind == CampusPetKind.RABBIT) 1.23f else 1.08f, 0f)
        val modelScale = if (kind == CampusPetKind.RABBIT) .86f else 1f
        private val view = rotationX(.15f) * rotationY(yaw) * rotationZ(tilt * .18f)
        private val headPivot = V(0f, 1.39f, .06f)
        private val headRot = rotationZ(tilt) * rotationY(
            if (motion == CampusPetMotion.THINK) -.16f else .045f * sin(cycle)) *
            rotationX(if (motion == CampusPetMotion.PET) -.09f * pulse else 0f)
        private val cream = tone(0xF7E8CF)
        private val lightCream = tone(0xFFEDD9)
        private val orange = tone(0xD99A57)
        private val pink = tone(0xD99999)
        private val faceInk = tone(0x493C39, .23f)
        private val nose = tone(0xB96E68, .20f)
        private val eye = tone(0x302C2D, .36f)
        private val earWhite = tone(0xEFC8BA)
        private val gray = tone(0x9EB2C3)
        private val grayPale = tone(0xCDD9D9)
        private val sage = tone(0x70A397, .07f)
        private val warm = tone(0xAD8761, .07f)
        private val fur = when (kind) {
            CampusPetKind.CAT -> cream
            CampusPetKind.RABBIT -> tone(0xF2E8D8)
            CampusPetKind.BEAR -> gray
        }
        private val secondary = if (kind == CampusPetKind.BEAR) grayPale else lightCream
        private val scarf = if (kind == CampusPetKind.BEAR) warm else sage

        init {
            // A cat's curled tail is a short curved chain of tapered ellipsoids,
            // each aimed in 3D. Rabbit and bear get round species-specific tails.
            when (kind) {
                CampusPetKind.CAT -> {
                    val swing = .07f * sin(cycle) + if (motion == CampusPetMotion.GREET) .06f * pulse * sin(cycle * 2f) else 0f
                    val a = V(.31f, .28f, -.27f)
                    val b = V(.60f, .30f + swing, -.30f)
                    val c = V(.86f, .43f + swing, -.25f)
                    val d = V(.93f, .63f + swing, -.17f)
                    val e = V(.88f, .77f + swing, -.11f)
                    tube(a, b, .13f, orange)
                    tube(b, c, .13f, orange)
                    tube(c, d, .115f, tone(0xBB7944))
                    tube(d, e, .104f, orange)
                    ball(e, V(.105f, .105f, .105f), cream)
                }
                CampusPetKind.RABBIT -> ball(V(.45f, .31f, -.26f), V(.24f, .24f, .24f), lightCream)
                CampusPetKind.BEAR -> ball(V(.37f, .31f, -.34f), V(.19f, .18f, .15f), gray)
            }
            // Squishy body, breast and seated back legs.
            ball(V(0f, .59f, -.025f), V(.48f, .56f * breathe, .40f), fur)
            ball(V(0f, .52f, .29f), V(.35f, .38f, .18f), secondary)
            ball(V(-.34f, .26f, -.03f), V(.27f, .24f, .28f), fur, rotationZ(-.18f))
            ball(V(.34f, .26f, -.03f), V(.27f, .24f, .28f), fur, rotationZ(.18f))
            // Warm knit collar and tiny fold; the original campus identity persists for all species.
            ball(V(0f, 1.01f, .06f), V(.43f, .12f, .36f), scarf)
            ball(V(.18f, .87f, .36f), V(.105f, .20f, .055f), scarf, rotationZ(-.29f))
            ball(V(.14f, .99f, .38f), V(.115f, .10f, .06f), scarf)
            val footMat = if (kind == CampusPetKind.BEAR) grayPale else secondary
            if (kind == CampusPetKind.RABBIT) {
                ball(V(-.27f, .15f, .34f), V(.20f, .145f, .33f), footMat, rotationX(-.10f))
                ball(V(.27f, .15f, .34f), V(.20f, .145f, .33f), footMat, rotationX(-.10f))
            } else {
                ball(V(-.28f, .15f, .30f), V(.23f, .16f, .28f), footMat)
                ball(V(.28f, .15f, .30f), V(.23f, .16f, .28f), footMat)
            }
            // Arms are posed in 3D. Greeting waves and thinking puts the paw by the cheek.
            val gesture = when (motion) {
                CampusPetMotion.GREET -> pulse
                CampusPetMotion.THINK -> .80f
                CampusPetMotion.HAPPY -> .65f * pulse
                else -> 0f
            }
            val wave = if (motion == CampusPetMotion.GREET) .14f * pulse * sin(cycle * 2f) else 0f
            val shoulder = V(.40f, .69f, .17f)
            val rightPaw = V(.35f + .26f * gesture + wave,
                .30f + .85f * gesture, .41f + .07f * gesture)
            val leftPaw = V(-.35f - if (motion == CampusPetMotion.HAPPY) .18f * pulse else 0f,
                .31f + if (motion == CampusPetMotion.HAPPY) .61f * pulse else 0f, .41f)
            tube(shoulder, rightPaw, .148f, fur)
            tube(V(-.40f,.69f,.17f), leftPaw, .148f, fur)
            ball(rightPaw, V(.158f, .164f, .142f), footMat)
            ball(leftPaw, V(.158f, .164f, .142f), footMat)
            if (gesture > .42f) {
                ball(rightPaw + V(0f, .005f, .132f), V(.081f, .071f, .023f), if (kind == CampusPetKind.BEAR) tone(0x9D7D79) else pink)
            }

            // Ears are behind the head. The cat's are tapered 3D solids, not drawn triangles.
            when (kind) {
                CampusPetKind.CAT -> for (s in listOf(-1f, 1f)) {
                    val r = rotationZ(-s * (.28f + .035f * pulse))
                    val earAt = V(s * .43f, 1.78f, -.015f)
                    cone(earAt, V(.27f, .30f, .165f), orange, r)
                    cone(earAt + r * V(0f,.010f,.135f), V(.145f,.215f,.047f), earWhite, r)
                    ball(earAt + r * V(0f,.270f,0f), V(.038f,.055f,.039f), orange, r, true)
                }
                CampusPetKind.RABBIT -> for (s in listOf(-1f, 1f)) {
                    val r = rotationZ(-s * (.19f + .045f * pulse)) * rotationX(if (s > 0f) .10f else -.08f)
                    val earAt = V(s * .28f, 1.96f, -.015f)
                    ball(earAt, V(.17f,.52f,.15f), fur, r, true)
                    ball(earAt + r * V(0f,.045f,.125f), V(.091f,.39f,.039f), earWhite, r, true)
                }
                CampusPetKind.BEAR -> for (s in listOf(-1f, 1f)) {
                    val earAt = V(s * .47f, 1.75f, 0f)
                    ball(earAt, V(.25f,.25f,.17f), gray, isHead = true)
                    ball(earAt + V(0f,0f,.146f), V(.124f,.137f,.055f), tone(0xC7B8B0), isHead = true)
                }
            }

            val headSurface = if (kind == CampusPetKind.CAT) tone(0xFCEDD5, texture = 1) else fur
            ball(V(0f,1.42f,.075f), V(.63f,.51f,.49f), headSurface, isHead = true)
            val muzzleY = 1.265f
            if (kind == CampusPetKind.BEAR) {
                ball(V(0f,muzzleY,.465f), V(.28f,.21f,.153f), grayPale, isHead = true)
            } else {
                ball(V(-.113f,muzzleY,.472f), V(.19f,.14f,.104f), secondary, isHead = true)
                ball(V(.113f,muzzleY,.472f), V(.19f,.14f,.104f), secondary, isHead = true)
            }
            // Recessed glossy eyes, tiny geometry-based catchlights, blush and nose.
            for (s in listOf(-1f, 1f)) {
                val eyeAt = V(s * .235f, 1.46f, .518f)
                ball(eyeAt, V(.082f, .098f * blink, .043f), eye, rotationZ(-s * .07f), true)
                if (blink > .45f) {
                    ball(eyeAt + V(-.022f,.031f * blink,.041f), V(.023f,.024f,.013f), tone(0xFFF8E8,.12f), isHead = true)
                }
                // Very subtle face blush, partially intersecting the cheek.
                ball(V(s * .35f,1.328f,.447f), V(.105f,.048f,.023f), tone(if (kind == CampusPetKind.BEAR) 0xC39C9C else 0xE8AA9A), rotationY(s * .35f), true)
            }
            val noseZ = if (kind == CampusPetKind.BEAR) .608f else .579f
            ball(V(0f,1.305f,noseZ), V(.067f,.047f,.036f), if (kind == CampusPetKind.BEAR) faceInk else nose, isHead = true)
            val mouthZ = noseZ - .028f
            tube(V(0f,1.272f,mouthZ), V(0f,1.232f,mouthZ+.004f), .012f, faceInk, true)
            for (s in listOf(-1f,1f)) {
                tube(V(0f,1.231f,mouthZ), V(s*.049f,1.207f,mouthZ), .012f, faceInk, true)
                tube(V(s*.049f,1.207f,mouthZ), V(s*.099f,1.230f,mouthZ-.012f), .012f, faceInk, true)
            }
        }

        private fun transformed(c: V, r: V, material: Tone, turn: M, isHead: Boolean, cone: Boolean) {
            val h = if (isHead) headPivot + headRot * (c-headPivot) else c
            val center = (view * (h - pivot + V(0f,hop,0f))) * modelScale
            val orientation = view * (if (isHead) headRot * turn else turn)
            parts += Part(center,r * modelScale,orientation,material,cone)
        }
        private fun ball(c: V, r: V, material: Tone, turn: M = M.identity, isHead: Boolean = false) =
            transformed(c,r,material,turn,isHead,false)
        private fun cone(c: V, r: V, material: Tone, turn: M) =
            transformed(c,r,material,turn,true,true)
        private fun tube(a: V,b: V,radius: Float,material: Tone,isHead: Boolean = false) {
            val direction = b-a
            val up = direction.normalized()
            val across = up.cross(if (abs(up.z) > .9f) V(1f,0f,0f) else V(0f,0f,1f)).normalized()
            val forward = across.cross(up)
            val turn = M(across,up,forward)
            ball((a+b)*.5f,V(radius, direction.length()*.5f + radius*.62f,radius),material,turn,isHead)
        }
    }

    private fun groundShadow(pixels: IntArray, pose: Pose) {
        // A soft, transparent contact shadow, separated from the backdrop.
        val y0 = CY + FOCAL * (pose.pivot.y * pose.modelScale * .99f) / CAMERA_Z - 3f
        val radiusX = (36f - 11f * pose.hop) * pose.modelScale
        val radiusY = (7f - 4f * pose.hop) * pose.modelScale
        val opacity = (.22f - .23f * pose.hop).coerceAtLeast(.08f)
        val start = max(0, floor(y0-radiusY).toInt())
        val end = min(PET_FRAME_SIZE-1, (y0+radiusY).toInt())
        for (y in start..end) for (x in max(0,(CX-radiusX).toInt())..min(PET_FRAME_SIZE-1,(CX+radiusX).toInt())) {
            val dx=(x+.5f-CX)/radiusX
            val dy=(y+.5f-y0)/radiusY
            val q=(1f-dx*dx-dy*dy).coerceAtLeast(0f)
            if (q>0f) {
                val a=(255f*opacity*q*q).toInt()
                pixels[y*PET_FRAME_SIZE+x]=(a shl 24) or 0x3C4D47
            }
        }
    }

    /** Inverse-transform perspective rays into local unit spheres/tapered cones,
     * solve their true ray/solid intersection, then transform geometric normals to camera space.
     */
    private fun raster(part: Part, pixels: IntArray, depths: FloatArray) {
        val c=part.center; val r=part.radii; val m=part.turn
        val bound=if (part.cone) sqrt(r.x*r.x+r.y*r.y+r.z*r.z) else max(r.x,max(r.y,r.z))
        val distance=CAMERA_Z-c.z
        val centerX=CX+c.x*FOCAL/distance
        val centerY=CY-c.y*FOCAL/distance
        val factor=bound*FOCAL/(distance-bound)
        val extentX=factor*(1f+abs(c.x)/distance)+1f
        val extentY=factor*(1f+abs(c.y)/distance)+1f
        val minX=max(0,(centerX-extentX).toInt())
        val maxX=min(PET_FRAME_SIZE-1,(centerX+extentX).toInt()+1)
        val minY=max(0,(centerY-extentY).toInt())
        val maxY=min(PET_FRAME_SIZE-1,(centerY+extentY).toInt()+1)
        if (minX>maxX || minY>maxY) return

        val o=origin-c
        val ox=o.dot(m.x)/r.x; val oy=o.dot(m.y)/r.y; val oz=o.dot(m.z)/r.z
        val ax=m.x.x/r.x; val bx=m.x.y/r.x; val cx=-m.x.z/r.x
        val ay=m.y.x/r.y; val by=m.y.y/r.y; val cy=-m.y.z/r.y
        val az=m.z.x/r.z; val bz=m.z.y/r.z; val cz=-m.z.z/r.z
        val ballC=ox*ox+oy*oy+oz*oz-1f
        for (y in minY..maxY) {
            val v=yRays[y]; val qx=bx*v+cx; val qy=by*v+cy; val qz=bz*v+cz
            for (x in minX..maxX) {
                val u=xRays[x]
                val dx=ax*u+qx; val dy=ay*u+qy; val dz=az*u+qz
                val index=y*PET_FRAME_SIZE+x
                val t: Float
                var cap=0f
                if (!part.cone) {
                    val a=dx*dx+dy*dy+dz*dz
                    val b=ox*dx+oy*dy+oz*dz
                    val disc=b*b-a*ballC
                    if (disc<0f) continue
                    t=(-b-sqrt(disc))/a
                } else {
                    // Tapered solid x²+z²=(.57-.43*y)², -1<=y<=1.
                    val f=.57f-.43f*oy
                    val slope=.43f*dy
                    val a=dx*dx+dz*dz-slope*slope
                    val b=ox*dx+oz*dz+f*slope
                    val cc=ox*ox+oz*oz-f*f
                    val disc=b*b-a*cc
                    var hit=Float.POSITIVE_INFINITY
                    if (disc>=0f && abs(a)>.000001f) {
                        val root=sqrt(disc)
                        val t1=(-b-root)/a; val t2=(-b+root)/a
                        if (t1>0f && oy+t1*dy in -1f..1f) hit=t1
                        if (t2>0f && t2<hit && oy+t2*dy in -1f..1f) hit=t2
                    }
                    if (abs(dy)>.000001f) {
                        for (side in -1..1 step 2) {
                            val tc=(side-oy)/dy
                            if (tc>0f && tc<hit) {
                                val xx=ox+tc*dx; val zz=oz+tc*dz
                                val rr=.57f-.43f*side
                                if (xx*xx+zz*zz<=rr*rr) { hit=tc; cap=side.toFloat() }
                            }
                        }
                    }
                    t=hit
                }
                if (t<=0f || t>=depths[index] || !t.isFinite()) continue
                val lx=ox+t*dx; val ly=oy+t*dy; val lz=oz+t*dz
                val nx=if (cap!=0f) 0f else lx/r.x
                val ny=if (cap!=0f) cap/r.y else if (part.cone) .43f*(.57f-.43f*ly)/r.y else ly/r.y
                val nz=if (cap!=0f) 0f else lz/r.z
                val wx=m.x.x*nx+m.y.x*ny+m.z.x*nz
                val wy=m.x.y*nx+m.y.y*ny+m.z.y*nz
                val wz=m.x.z*nx+m.y.z*ny+m.z.z*nz
                val len=sqrt(wx*wx+wy*wy+wz*wz).coerceAtLeast(.0001f)
                pixels[index]=shade(part.material,wx/len,wy/len,wz/len,lx,ly,lz)
                depths[index]=t
            }
        }
    }

    private fun shade(mat: Tone,nx: Float,ny: Float,nz: Float,lx: Float,ly: Float,lz: Float): Int {
        val key=max(0f,nx*light.x+ny*light.y+nz*light.z)
        val bounce=max(0f,nx*fill.x+ny*fill.y+nz*fill.z)
        val s=max(0f,nx*half.x+ny*half.y+nz*half.z)
        val s2=s*s; val s4=s2*s2; val s8=s4*s4
        val spec=mat.gloss*s8*s8
        val value=.45f + .52f*key + .16f*bounce + .035f*max(0f,ny)
        var red=mat.r; var green=mat.g; var blue=mat.b
        if (mat.texture==1) {
            // Smooth orange cap and a cream blaze; continuous on the curved head.
            val cap=smooth(.14f,.25f,ly+.15f*abs(lx))
            val blaze=smooth(.045f,.24f,abs(lx) + .08f*ly)
            val back=smooth(.05f,-.11f,lz)
            val amount=max(cap*max(blaze,back), back*.76f)
            val stripePosition=abs(abs(lx)-.34f-.10f*ly)
            val stripe=(1f-smooth(.022f,.065f,stripePosition))*smooth(.46f,.79f,ly)*amount
            red=mix(red,218f,amount)-17f*stripe
            green=mix(green,154f,amount)-24f*stripe
            blue=mix(blue,92f,amount)-24f*stripe
        }
        // Soft diffuse and specular highlights, with warmer key and cooler reflected fill.
        val rr=(red*value+255f*spec+7f*key).toInt().coerceIn(0,255)
        val gg=(green*value+246f*spec+5f*key).toInt().coerceIn(0,255)
        val bb=(blue*value+232f*spec+7f*bounce).toInt().coerceIn(0,255)
        return (255 shl 24) or (rr shl 16) or (gg shl 8) or bb
    }

    private fun smooth(a: Float,b: Float,x: Float): Float {
        val t=((x-a)/(b-a)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }
    private fun mix(a: Float,b: Float,t: Float)=a+(b-a)*t
    private data class Tone(val r: Float,val g: Float,val b: Float,val gloss: Float,val texture: Int)
    private fun tone(rgb: Int,gloss: Float=.085f,texture: Int=0) =
        Tone(((rgb shr 16) and 255).toFloat(),((rgb shr 8) and 255).toFloat(),(rgb and 255).toFloat(),gloss,texture)
    private data class Part(val center: V,val radii: V,val turn: M,val material: Tone,val cone: Boolean)
    private data class V(val x:Float,val y:Float,val z:Float) {
        operator fun plus(v: V)=V(x+v.x,y+v.y,z+v.z)
        operator fun minus(v: V)=V(x-v.x,y-v.y,z-v.z)
        operator fun times(k: Float)=V(x*k,y*k,z*k)
        fun dot(v: V)=x*v.x+y*v.y+z*v.z
        fun cross(v: V)=V(y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x)
        fun length()=sqrt(dot(this))
        fun normalized()=this*(1f/length().coerceAtLeast(.0001f))
    }
    private data class M(val x: V,val y: V,val z: V) {
        operator fun times(v: V)=x*v.x+y*v.y+z*v.z
        operator fun times(m: M)=M(this*m.x,this*m.y,this*m.z)
        companion object { val identity=M(V(1f,0f,0f),V(0f,1f,0f),V(0f,0f,1f)) }
    }
    private fun rotationX(a: Float): M {
        val c=cos(a); val s=sin(a)
        return M(V(1f,0f,0f),V(0f,c,s),V(0f,-s,c))
    }
    private fun rotationY(a: Float): M {
        val c=cos(a); val s=sin(a)
        return M(V(c,0f,-s),V(0f,1f,0f),V(s,0f,c))
    }
    private fun rotationZ(a: Float): M {
        val c=cos(a); val s=sin(a)
        return M(V(c,s,0f),V(-s,c,0f),V(0f,0f,1f))
    }
}
