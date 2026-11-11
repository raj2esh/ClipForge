package app.clipforge.render

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import app.clipforge.core.model.ColorAdjust
import kotlin.math.pow

/** Wipe mask applied in the shader of the clip that is on top during a WIPE transition. times are clip-local µs. */
data class WipeSpec(val reveal: Boolean, val startUs: Long, val durationUs: Long)

/**
 * ONE shader implements every colour/visual effect plus the black fades and the wipe mask. Because preview
 * (CompositionPlayer) and export (Transformer) both run Media3's GL effect chain, the same shader code renders
 * both: an effect cannot appear in the preview and be missing from the export.
 */
@UnstableApi
class ColorGradeEffect(
    private val adj: ColorAdjust,
    private val fadeInBlackUs: Long = 0,
    private val fadeOutBlackUs: Long = 0,
    private val clipDurationUs: Long = 0,
    private val wipe: WipeSpec? = null,
    /** Effects receive *sequence* time; subtracting the clip's start gives clip-local time. */
    private val clipStartUs: Long = 0,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = try {
        Program(adj, fadeInBlackUs, fadeOutBlackUs, clipDurationUs, wipe, clipStartUs, useHdr)
    } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }

    override fun isNoOp(inputWidth: Int, inputHeight: Int) =
        adj.isNeutral && fadeInBlackUs == 0L && fadeOutBlackUs == 0L && wipe == null

    private class Program(
        val a: ColorAdjust, val fin: Long, val fout: Long, val dur: Long, val wipe: WipeSpec?, val start: Long, useHdr: Boolean,
    ) : BaseGlShaderProgram(useHdr, 1) {
        private val gl = GlProgram(VERTEX, FRAGMENT)
        private var w = 1; private var h = 1
        init { gl.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4) }

        override fun configure(inputWidth: Int, inputHeight: Int): Size { w = inputWidth; h = inputHeight; return Size(inputWidth, inputHeight) }

        override fun drawFrame(inputTexId: Int, sequenceTimeUs: Long) {
            val presentationTimeUs = sequenceTimeUs - start
            try {
                gl.use()
                gl.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                gl.setFloatsUniform("uTexel", floatArrayOf(1f / w, 1f / h))
                gl.setFloatUniform("uBrightness", a.brightness)
                gl.setFloatUniform("uContrast", a.contrast)
                gl.setFloatUniform("uSaturation", a.saturation)
                gl.setFloatUniform("uExposure", 2f.pow(a.exposure))
                gl.setFloatUniform("uTemp", a.temperature)
                gl.setFloatUniform("uTint", a.tint)
                gl.setFloatUniform("uSharp", a.sharpness)
                gl.setFloatUniform("uVignette", a.vignette)
                gl.setFloatUniform("uBlurR", a.blur * 0.012f * h)
                gl.setFloatUniform("uFade", a.fade)
                gl.setFloatUniform("uGray", if (a.grayscale) 1f else 0f)
                gl.setFloatUniform("uSepia", a.sepia)
                gl.setFloatUniform("uBlack", blackFactor(presentationTimeUs))
                val (wm, wp) = wipeState(presentationTimeUs)
                gl.setFloatUniform("uWipeMode", wm); gl.setFloatUniform("uWipeP", wp)
                gl.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e, presentationTimeUs) }
        }

        private fun blackFactor(t: Long): Float {
            var f = 1f
            if (fin > 0) f = minOf(f, (t.toFloat() / fin).coerceIn(0f, 1f))
            if (fout > 0 && dur > 0) f = minOf(f, ((dur - t).toFloat() / fout).coerceIn(0f, 1f))
            return f
        }
        private fun wipeState(t: Long): Pair<Float, Float> {
            val ws = wipe ?: return 0f to 0f
            val p = ((t - ws.startUs).toFloat() / ws.durationUs).coerceIn(0f, 1f)
            return (if (ws.reveal) 1f else 2f) to p
        }

        override fun release() { super.release(); try { gl.delete() } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) } }
    }

    companion object {
        private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTex;
void main() { gl_Position = aFramePosition; vTex = aFramePosition.xy * 0.5 + 0.5; }
"""
        private const val FRAGMENT = """
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uTexel;
uniform float uBrightness, uContrast, uSaturation, uExposure, uTemp, uTint, uSharp, uVignette, uBlurR, uFade, uGray, uSepia, uBlack, uWipeMode, uWipeP;
varying vec2 vTex;
void main() {
  vec4 src = texture2D(uTexSampler, vTex);
  vec3 c = src.rgb;
  if (uBlurR > 0.01) {
    vec2 r = uTexel * uBlurR;
    vec3 s = c * 0.16;
    s += 0.10 * (texture2D(uTexSampler, vTex + vec2( r.x, 0.0)).rgb + texture2D(uTexSampler, vTex + vec2(-r.x, 0.0)).rgb
               + texture2D(uTexSampler, vTex + vec2(0.0,  r.y)).rgb + texture2D(uTexSampler, vTex + vec2(0.0, -r.y)).rgb);
    s += 0.11 * (texture2D(uTexSampler, vTex + r).rgb + texture2D(uTexSampler, vTex - r).rgb
               + texture2D(uTexSampler, vTex + vec2(r.x, -r.y)).rgb + texture2D(uTexSampler, vTex + vec2(-r.x, r.y)).rgb);
    c = s;
  }
  if (uSharp > 0.0) {
    vec3 n = texture2D(uTexSampler, vTex + vec2(uTexel.x, 0.0)).rgb + texture2D(uTexSampler, vTex - vec2(uTexel.x, 0.0)).rgb
           + texture2D(uTexSampler, vTex + vec2(0.0, uTexel.y)).rgb + texture2D(uTexSampler, vTex - vec2(0.0, uTexel.y)).rgb;
    c += uSharp * 2.0 * (c - n * 0.25);
  }
  c *= uExposure;
  c.r *= 1.0 + 0.30 * uTemp; c.b *= 1.0 - 0.30 * uTemp;
  c.g *= 1.0 - 0.20 * uTint; c.r *= 1.0 + 0.08 * uTint; c.b *= 1.0 + 0.08 * uTint;
  c += uBrightness;
  c = (c - 0.5) * (1.0 + uContrast) + 0.5;
  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
  c = mix(vec3(l), c, 1.0 + uSaturation);
  if (uGray > 0.5) c = vec3(l);
  if (uSepia > 0.0) {
    vec3 sp = vec3(dot(c, vec3(0.393, 0.769, 0.189)), dot(c, vec3(0.349, 0.686, 0.168)), dot(c, vec3(0.272, 0.534, 0.131)));
    c = mix(c, sp, uSepia);
  }
  c = mix(c, vec3(0.5) * 0.35 + c * 0.75, uFade);
  if (uVignette > 0.0) {
    vec2 d = vTex - 0.5;
    float v = smoothstep(0.35, 0.95, length(d * vec2(1.0, 1.0)) * 1.25);
    c *= 1.0 - uVignette * v;
  }
  c = clamp(c, 0.0, 1.0) * uBlack;
  float a = src.a;
  if (uWipeMode > 0.5) {
    float edge = 0.015;
    float vis = (uWipeMode < 1.5) ? 1.0 - smoothstep(uWipeP - edge, uWipeP + edge, vTex.x)
                                  : smoothstep(uWipeP - edge, uWipeP + edge, vTex.x);
    if (uWipeP <= 0.0) vis = (uWipeMode < 1.5) ? 0.0 : 1.0;
    if (uWipeP >= 1.0) vis = (uWipeMode < 1.5) ? 1.0 : 0.0;
    a *= vis;
  }
  gl_FragColor = vec4(c, a);
}
"""
    }
}
