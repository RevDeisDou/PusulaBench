package dev.pusula.bench

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class GpuResult(
    val time: Long,
    val renderer: String,
    val vendor: String,
    val glVersion: String,
    val rates: List<Double>,
    val startTemp: Double?,
    val endTemp: Double?,
    val thermal: Int?,
    val trace: RunTrace? = null,
    val power: PowerStats? = null,
) {
    init {
        require(rates.size == 4 && rates.all { it.isFinite() && it > 0.0 })
    }

    private val meanRate = exp(rates.map { ln(it) }.average())

    // Scale geometric mean of 4 offscreen GPU frames/s rates into a clean readable score.
    val score: Int = (meanRate * 50.0).roundToInt().coerceAtLeast(1)
}

internal data class GpuInfo(
    val renderer: String,
    val vendor: String,
    val glVersion: String,
)

/**
 * Offscreen EGL14 + OpenGL ES 3.0 GPU benchmark (Android 6.0+ compatible, no VSync cap).
 *
 * Uses dedicated offscreen FBOs with `glFinish()` and a 1x1 `glReadPixels` checksum readback
 * on every frame so mobile GPU drivers cannot skip or defer fragment/vertex shader execution.
 */
internal object GpuBenchmark {
    private const val RAYMARCH_SIZE = 512
    private const val FULL_SIZE = 1024
    private const val GEOM_TRIANGLES = 65_536

    fun probeInfo(): GpuInfo = runCatching {
        val egl = EglSession.create()
        try {
            egl.info
        } finally {
            egl.close()
        }
    }.getOrDefault(GpuInfo("OpenGL ES 3.0", "", ""))

    suspend fun run(
        temperature: () -> Double?,
        thermal: () -> Int?,
        onProgress: (Float, String) -> Unit,
    ): GpuResult {
        val glThread = Executors.newSingleThreadExecutor { r -> Thread(r, "pusula-gl") }
        val dispatcher = glThread.asCoroutineDispatcher()
        return try {
            withContext(dispatcher) {
                runOnGlThread(temperature, thermal, onProgress)
            }
        } finally {
            dispatcher.close()
            glThread.shutdownNow()
        }
    }

    private suspend fun runOnGlThread(
        temperature: () -> Double?,
        thermal: () -> Int?,
        onProgress: (Float, String) -> Unit,
    ): GpuResult {
        val ctx = currentCoroutineContext()
        ctx.ensureActive()

        val startTemp = temperature()
        var peakThermal: Int? = null
        fun checkHeat() {
            val status = thermal() ?: return
            peakThermal = maxOf(peakThermal ?: status, status)
            if (status >= 3) throw HeatLimit()
        }

        val egl = EglSession.create()
        try {
            val info = egl.info
            val suites = listOf(
                "Işın İzleme" to buildRaymarchRunner(),
                "Gölgelendirici" to buildAluRunner(),
                "Doku & Bellek" to buildTextureRunner(),
                "Geometri" to buildGeometryRunner(),
            )
            try {
                // Verify each shader renders non-zero deterministic pixels before measuring.
                val checkPixel = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
                for ((name, runner) in suites) {
                    val sum = runner.renderFrame(0, checkPixel)
                    check(sum != 0) { "GPU shader $name produced empty output" }
                }

                // 4 workloads × (250ms warmup + 3×700ms bursts) + 3×500ms pauses = ~10.9s compute + pauses (~13-18s wall).
                val totalMs = 4L * (250L + 3L * 700L) + 3L * 500L
                var elapsed = 0L

                val rates = suites.mapIndexed { idx, (name, runner) ->
                    fun progressFor(ms: Long): Float =
                        (ms.toFloat() / totalMs.toFloat()).coerceIn(0f, 0.98f)

                    fun measureBurst(millis: Long, part: String): Double {
                        checkHeat()
                        ctx.ensureActive()
                        onProgress(progressFor(elapsed), "GPU · $name · $part")
                        elapsed += millis
                        val deadline = System.nanoTime() + millis * 1_000_000L
                        val t0 = System.nanoTime()
                        var frames = 0
                        while (true) {
                            ctx.ensureActive()
                            runner.renderFrame(idx * 10_000 + frames, checkPixel)
                            frames++
                            if (System.nanoTime() >= deadline) break
                        }
                        val dtNs = (System.nanoTime() - t0).coerceAtLeast(1L)
                        return (frames * 1_000_000_000.0 / dtNs).coerceAtLeast(1e-6)
                    }

                    measureBurst(250L, "Isınma")
                    val median = List(3) { measureBurst(700L, "${it + 1}/3") }.sorted()[1]
                    if (idx + 1 < suites.size) {
                        onProgress(progressFor(elapsed), "GPU · Soğuma")
                        delay(500L)
                        elapsed += 500L
                    }
                    median
                }

                checkHeat()
                ctx.ensureActive()
                onProgress(1f, "Sonuçlar kaydediliyor")
                return GpuResult(
                    time = System.currentTimeMillis(),
                    renderer = info.renderer,
                    vendor = info.vendor,
                    glVersion = info.glVersion,
                    rates = rates,
                    startTemp = startTemp,
                    endTemp = temperature(),
                    thermal = peakThermal,
                )
            } finally {
                suites.forEach { (_, r) -> runCatching { r.close() } }
            }
        } finally {
            egl.close()
        }
    }

    private interface GpuWorkload : AutoCloseable {
        fun renderFrame(frameIndex: Int, pixelBuf: ByteBuffer): Int
    }

    private class EglSession private constructor(
        private val display: EGLDisplay,
        private val context: EGLContext,
        private val surface: EGLSurface,
        val info: GpuInfo,
    ) : AutoCloseable {
        override fun close() {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }

        companion object {
            fun create(): EglSession {
                val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                check(display != EGL14.EGL_NO_DISPLAY) { "EGL display unavailable" }
                val version = IntArray(2)
                check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init failed" }

                val configAttribs = intArrayOf(
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RENDERABLE_TYPE, 0x00000040, // EGL_OPENGL_ES3_BIT_KHR
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16,
                    EGL14.EGL_NONE,
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                var ok = EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, num, 0) && num[0] > 0
                if (!ok) {
                    // Fallback to EGL_OPENGL_ES2_BIT config which still allows ES 3.0 context creation on some Android 6 drivers.
                    configAttribs[3] = EGL14.EGL_OPENGL_ES2_BIT
                    ok = EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, num, 0) && num[0] > 0
                }
                check(ok && configs[0] != null) { "No suitable EGL config" }
                val config = configs[0]!!

                val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                check(context != EGL14.EGL_NO_CONTEXT) { "OpenGL ES 3.0 context creation failed" }

                val surfAttribs = intArrayOf(
                    EGL14.EGL_WIDTH, 16,
                    EGL14.EGL_HEIGHT, 16,
                    EGL14.EGL_NONE,
                )
                val surface = EGL14.eglCreatePbufferSurface(display, config, surfAttribs, 0)
                check(surface != EGL14.EGL_NO_SURFACE) { "EGL pbuffer surface failed" }

                check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent failed" }

                val renderer = GLES30.glGetString(GLES30.GL_RENDERER)?.trim().orEmpty()
                val vendor = GLES30.glGetString(GLES30.GL_VENDOR)?.trim().orEmpty()
                val glVersion = GLES30.glGetString(GLES30.GL_VERSION)?.trim().orEmpty()
                return EglSession(display, context, surface, GpuInfo(renderer, vendor, glVersion))
            }
        }
    }

    private fun compileProgram(vsSrc: String, fsSrc: String): Int {
        fun compile(type: Int, src: String): Int {
            val id = GLES30.glCreateShader(type)
            GLES30.glShaderSource(id, src)
            GLES30.glCompileShader(id)
            val status = IntArray(1)
            GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(id)
                GLES30.glDeleteShader(id)
                error("GLSL compile error: $log")
            }
            return id
        }
        val vs = compile(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            error("GLSL link error: $log")
        }
        return prog
    }

    private class OffscreenTarget(val size: Int, withDepth: Boolean = false) : AutoCloseable {
        val fbo: Int
        val colorTex: Int
        val depthRb: Int

        init {
            val fbos = IntArray(1)
            val texs = IntArray(1)
            GLES30.glGenFramebuffers(1, fbos, 0)
            GLES30.glGenTextures(1, texs, 0)
            fbo = fbos[0]
            colorTex = texs[0]

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorTex)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, size, size, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null,
            )

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, colorTex, 0,
            )

            if (withDepth) {
                val rbs = IntArray(1)
                GLES30.glGenRenderbuffers(1, rbs, 0)
                depthRb = rbs[0]
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depthRb)
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, size, size)
                GLES30.glFramebufferRenderbuffer(
                    GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
                    GLES30.GL_RENDERBUFFER, depthRb,
                )
            } else {
                depthRb = 0
            }

            val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "FBO incomplete: $status" }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        override fun close() {
            if (depthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(depthRb), 0)
            GLES30.glDeleteTextures(1, intArrayOf(colorTex), 0)
            GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        }
    }

    private fun readBackPixel(x: Int, y: Int, buf: ByteBuffer): Int {
        buf.clear()
        GLES30.glFinish()
        GLES30.glReadPixels(x, y, 1, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        val r = buf.get(0).toInt() and 0xFF
        val g = buf.get(1).toInt() and 0xFF
        val b = buf.get(2).toInt() and 0xFF
        val a = buf.get(3).toInt() and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private const val FULLSCREEN_VS = """#version 300 es
precision highp float;
out vec2 vUv;
void main() {
    vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
    vUv = pos * 0.5 + 0.5;
    gl_Position = vec4(pos, 0.0, 1.0);
}
"""

    // Workload 0: 512x512 3D SDF Raymarching + Soft Shadows + Specular Lighting
    private const val RAYMARCH_FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform float uTime;
out vec4 fragColor;

float mapScene(vec3 p) {
    vec3 q = p;
    q.xz = mod(q.xz + 2.0, 4.0) - 2.0;
    float s1 = length(q - vec3(0.0, 0.25 * sin(uTime + p.x), 0.0)) - 0.68;
    vec3 b = abs(q - vec3(0.0, -0.85, 0.0)) - vec3(0.9, 0.2, 0.9);
    float box = length(max(b, 0.0)) + min(max(b.x, max(b.y, b.z)), 0.0);
    float plane = p.y + 1.15;
    return min(min(s1, box), plane);
}

vec3 calcNormal(vec3 p) {
    vec2 e = vec2(0.002, 0.0);
    return normalize(vec3(
        mapScene(p + e.xyy) - mapScene(p - e.xyy),
        mapScene(p + e.yxy) - mapScene(p - e.yxy),
        mapScene(p + e.yyx) - mapScene(p - e.yyx)
    ));
}

void main() {
    vec2 uv = vUv * 2.0 - 1.0;
    vec3 ro = vec3(sin(uTime * 0.4) * 2.2, 0.9, uTime * 0.6);
    vec3 rd = normalize(vec3(uv.x, uv.y - 0.15, 1.35));

    float t = 0.0;
    float hit = 0.0;
    for (int i = 0; i < 48; i++) {
        vec3 p = ro + rd * t;
        float d = mapScene(p);
        if (d < 0.002) { hit = 1.0; break; }
        t += d * 0.85;
        if (t > 24.0) break;
    }

    vec3 col = vec3(0.08, 0.12, 0.22);
    if (hit > 0.5) {
        vec3 p = ro + rd * t;
        vec3 n = calcNormal(p);
        vec3 l = normalize(vec3(0.6, 0.9, -0.4));
        float diff = max(dot(n, l), 0.0);
        // Soft shadow march
        float sh = 1.0;
        float st = 0.03;
        for (int s = 0; s < 16; s++) {
            float h = mapScene(p + l * st);
            sh = min(sh, 8.0 * h / st);
            st += clamp(h, 0.04, 0.4);
            if (sh < 0.05 || st > 6.0) break;
        }
        sh = clamp(sh, 0.15, 1.0);
        vec3 hvec = normalize(l - rd);
        float spec = pow(max(dot(n, hvec), 0.0001), 32.0);
        col = vec3(0.18, 0.72, 0.68) * (0.2 + 0.8 * diff * sh) + vec3(0.95, 0.65, 0.42) * spec * sh;
        col *= exp(-0.045 * t);
    }
    fragColor = vec4(clamp(col, 0.05, 1.0), 1.0);
}
"""

    // Workload 1: 1024x1024 Heavy FP32 Shader ALU (FMA + transcendentals + fractal turbulence)
    private const val ALU_FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform float uTime;
out vec4 fragColor;

void main() {
    vec4 acc = vec4(vUv * 3.14159, uTime * 0.13, 1.0);
    vec4 c = vec4(0.37, 0.61, 0.83, 0.29);
    for (int i = 0; i < 64; i++) {
        float fi = float(i) * 0.17 + uTime * 0.07;
        vec4 s = sin(acc.yzwx * 1.73 + fi);
        vec4 t = cos(acc.zwxy * 1.41 - fi * 0.63);
        acc = fract(acc * 1.19 + s * t + c * 0.47);
        acc = acc * acc + vec4(0.11, 0.23, 0.31, 0.19);
    }
    fragColor = vec4(clamp(abs(acc.rgb), 0.05, 1.0), 1.0);
}
"""

    // Workload 2: 1024x1024 Multi-Pass Texture Bandwidth & 25-tap Filtering
    private const val TEXTURE_FS = """#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexel;
uniform float uPhase;
out vec4 fragColor;

void main() {
    vec4 sum = vec4(0.0);
    float wSum = 0.0;
    vec4 center = texture(uTex, vUv);
    for (int dy = -2; dy <= 2; dy++) {
        for (int dx = -2; dx <= 2; dx++) {
            vec2 off = vec2(float(dx), float(dy)) * uTexel * (1.0 + uPhase * 0.5);
            vec4 s = texture(uTex, vUv + off);
            float diff = dot(abs(s.rgb - center.rgb), vec3(1.0));
            float w = exp(-0.25 * float(dx * dx + dy * dy) - diff * 1.5);
            sum += s * w;
            wSum += w;
        }
    }
    fragColor = vec4(clamp(sum.rgb / max(wSum, 0.001), 0.05, 1.0), 1.0);
}
"""

    // Workload 3: 65,536 Instanced Lit 3D Triangles with Depth Test (Vertex + Rasterizer + ROP)
    private const val GEOM_VS = """#version 300 es
precision highp float;
uniform float uAngle;
out vec3 vColor;

void main() {
    int id = gl_InstanceID;
    int vid = gl_VertexID;
    float grid = 256.0;
    float gx = float(id & 255) / grid * 2.0 - 1.0;
    float gy = float((id >> 8) & 255) / grid * 2.0 - 1.0;
    float phase = float(id) * 0.013 + uAngle;
    float ca = cos(phase);
    float sa = sin(phase);
    vec2 local = (vid == 0) ? vec2(0.0, 0.018) : ((vid == 1) ? vec2(-0.015, -0.012) : vec2(0.015, -0.012));
    vec2 rot = vec2(local.x * ca - local.y * sa, local.x * sa + local.y * ca);
    float z = sin(gx * 4.0 + uAngle) * cos(gy * 4.0 - uAngle) * 0.5;
    gl_Position = vec4(gx + rot.x, gy + rot.y, z, 1.0);
    vColor = vec3(0.25 + 0.5 * (ca * 0.5 + 0.5), 0.45 + 0.4 * (sa * 0.5 + 0.5), 0.65 - 0.3 * z);
}
"""

    private const val GEOM_FS = """#version 300 es
precision highp float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, 1.0);
}
"""

    private fun buildRaymarchRunner(): GpuWorkload {
        val target = OffscreenTarget(RAYMARCH_SIZE)
        val prog = compileProgram(FULLSCREEN_VS, RAYMARCH_FS)
        val uTime = GLES30.glGetUniformLocation(prog, "uTime")
        return object : GpuWorkload {
            override fun renderFrame(frameIndex: Int, pixelBuf: ByteBuffer): Int {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
                GLES30.glViewport(0, 0, target.size, target.size)
                GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                GLES30.glUseProgram(prog)
                GLES30.glUniform1f(uTime, (frameIndex % 1024) * 0.031f + 0.5f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                return readBackPixel(target.size / 2, target.size / 2, pixelBuf)
            }

            override fun close() {
                GLES30.glDeleteProgram(prog)
                target.close()
            }
        }
    }

    private fun buildAluRunner(): GpuWorkload {
        val target = OffscreenTarget(FULL_SIZE)
        val prog = compileProgram(FULLSCREEN_VS, ALU_FS)
        val uTime = GLES30.glGetUniformLocation(prog, "uTime")
        return object : GpuWorkload {
            override fun renderFrame(frameIndex: Int, pixelBuf: ByteBuffer): Int {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
                GLES30.glViewport(0, 0, target.size, target.size)
                GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                GLES30.glUseProgram(prog)
                GLES30.glUniform1f(uTime, (frameIndex % 1024) * 0.07f + 1.0f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                return readBackPixel(target.size / 2, target.size / 2, pixelBuf)
            }

            override fun close() {
                GLES30.glDeleteProgram(prog)
                target.close()
            }
        }
    }

    private fun buildTextureRunner(): GpuWorkload {
        val targetA = OffscreenTarget(FULL_SIZE)
        val targetB = OffscreenTarget(FULL_SIZE)
        // Populate targetA with procedural high-frequency 1024x1024 RGBA texture (4 MiB).
        val pixels = ByteBuffer.allocateDirect(FULL_SIZE * FULL_SIZE * 4)
        var s = 0x12345678
        for (i in 0 until FULL_SIZE * FULL_SIZE) {
            s = s * 1664525 + 1013904223
            pixels.put(((s ushr 24) and 0xFF).toByte())
            pixels.put(((s ushr 16) and 0xFF).toByte())
            pixels.put(((s ushr 8) and 0xFF).toByte())
            pixels.put(0xFF.toByte())
        }
        pixels.flip()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, targetA.colorTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, FULL_SIZE, FULL_SIZE,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels,
        )

        val prog = compileProgram(FULLSCREEN_VS, TEXTURE_FS)
        val uTex = GLES30.glGetUniformLocation(prog, "uTex")
        val uTexel = GLES30.glGetUniformLocation(prog, "uTexel")
        val uPhase = GLES30.glGetUniformLocation(prog, "uPhase")
        val invSize = 1f / FULL_SIZE.toFloat()

        return object : GpuWorkload {
            override fun renderFrame(frameIndex: Int, pixelBuf: ByteBuffer): Int {
                GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                GLES30.glUseProgram(prog)
                GLES30.glUniform1i(uTex, 0)
                GLES30.glUniform2f(uTexel, invSize, invSize)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

                // 4 ping-pong passes = 16 MiB write + 400M texture taps per frame.
                var src = targetA
                var dst = targetB
                for (pass in 0 until 4) {
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, dst.fbo)
                    GLES30.glViewport(0, 0, dst.size, dst.size)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src.colorTex)
                    GLES30.glUniform1f(uPhase, ((frameIndex + pass) % 4).toFloat())
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                    val tmp = src
                    src = dst
                    dst = tmp
                }
                return readBackPixel(src.size / 2, src.size / 2, pixelBuf)
            }

            override fun close() {
                GLES30.glDeleteProgram(prog)
                targetA.close()
                targetB.close()
            }
        }
    }

    private fun buildGeometryRunner(): GpuWorkload {
        val target = OffscreenTarget(FULL_SIZE, withDepth = true)
        val prog = compileProgram(GEOM_VS, GEOM_FS)
        val uAngle = GLES30.glGetUniformLocation(prog, "uAngle")
        return object : GpuWorkload {
            override fun renderFrame(frameIndex: Int, pixelBuf: ByteBuffer): Int {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fbo)
                GLES30.glViewport(0, 0, target.size, target.size)
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glClearColor(0.06f, 0.10f, 0.18f, 1.0f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                GLES30.glUseProgram(prog)
                GLES30.glUniform1f(uAngle, (frameIndex % 1024) * 0.05f + 0.3f)
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, 3, GEOM_TRIANGLES)
                return readBackPixel(target.size / 2, target.size / 2, pixelBuf)
            }

            override fun close() {
                GLES30.glDeleteProgram(prog)
                target.close()
            }
        }
    }
}
