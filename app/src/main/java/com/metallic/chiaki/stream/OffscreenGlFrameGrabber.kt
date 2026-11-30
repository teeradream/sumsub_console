package com.metallic.chiaki.stream

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Headless OpenGL ES 2.0 + EGL14 offscreen frame grabber backed by a SurfaceTexture.
 *
 * Why EGL SurfaceTexture instead of ImageReader(YUV):
 * - Every Android hardware AMediaCodec (Snapdragon, Exynos, MediaTek, Tensor) natively supports
 *   decoding H.264/H.265 into a Surface(SurfaceTexture) and hot-swapping via AMediaCodec_setOutputSurface.
 * - Continuously drains incoming frames via onFrameAvailable -> updateTexImage() so the decoder
 *   never blocks even while the phone screen is locked or the user is in another app.
 * - Captures crisp RGBA Bitmaps on demand via glReadPixels without needing any visible SurfaceView.
 */
class OffscreenGlFrameGrabber(
    val captureWidth: Int = 1280,
    val captureHeight: Int = 720
) {
    companion object {
        private const val TAG = "OffscreenGlGrabber"

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """

        // Vertex Y flipped relative to texCoord so glReadPixels (bottom-up) writes a right-side-up Bitmap directly
        private val QUAD_COORDS = floatArrayOf(
            -1.0f, -1.0f,  0.0f, 1.0f,
             1.0f, -1.0f,  1.0f, 1.0f,
            -1.0f,  1.0f,  0.0f, 0.0f,
             1.0f,  1.0f,  1.0f, 0.0f
        )
    }

    private val glThread = HandlerThread("SUMSUB-GL-Offscreen").apply { start() }
    private val glHandler = Handler(glThread.looper)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var oesTexId: Int = 0
    private var programId: Int = 0
    private var aPositionLoc: Int = -1
    private var aTexCoordLoc: Int = -1
    private var uTexMatrixLoc: Int = -1
    private var vertexBuffer: FloatBuffer? = null
    private var pixelBuffer: ByteBuffer? = null

    private var surfaceTexture: SurfaceTexture? = null
    @Volatile
    var surface: Surface? = null
        private set

    private val texMatrix = FloatArray(16)
    @Volatile
    private var hasReceivedFrame = false
    @Volatile
    private var isInitialized = false
    private val released = AtomicBoolean(false)

    init {
        val latch = CountDownLatch(1)
        glHandler.post {
            try {
                initGlResources()
                isInitialized = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init offscreen EGL grabber: ${e.message}", e)
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {}
    }

    private fun initGlResources() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) throw RuntimeException("Unable to get EGL14 display")
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw RuntimeException("Unable to initialize EGL14")
        }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
            throw RuntimeException("Unable to find suitable EGL14 config")
        }
        val config = configs[0]!!

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) throw RuntimeException("Unable to create EGL14 context")

        val pbufferAttribs = intArrayOf(
            EGL14.EGL_WIDTH, captureWidth,
            EGL14.EGL_HEIGHT, captureHeight,
            EGL14.EGL_NONE
        )
        eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, config, pbufferAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) throw RuntimeException("Unable to create EGL14 Pbuffer")

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw RuntimeException("eglMakeCurrent failed")
        }

        // Compile OES textured quad program
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES20.glCreateProgram()
        GLES20.glAttachShader(programId, vShader)
        GLES20.glAttachShader(programId, fShader)
        GLES20.glLinkProgram(programId)
        GLES20.glDeleteShader(vShader)
        GLES20.glDeleteShader(fShader)

        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")

        val texIds = IntArray(1)
        GLES20.glGenTextures(1, texIds, 0)
        oesTexId = texIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        vertexBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_COORDS)
                position(0)
            }
        pixelBuffer = ByteBuffer.allocateDirect(captureWidth * captureHeight * 4)
            .order(ByteOrder.nativeOrder())

        val st = SurfaceTexture(oesTexId)
        st.setDefaultBufferSize(captureWidth, captureHeight)
        st.setOnFrameAvailableListener({
            if (released.get()) return@setOnFrameAvailableListener
            try {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
                hasReceivedFrame = true
            } catch (_: Exception) {}
        }, glHandler)
        surfaceTexture = st
        surface = Surface(st)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    fun captureFrame(onFrame: (Bitmap?) -> Unit) {
        if (released.get() || !isInitialized || !hasReceivedFrame) {
            onFrame(null)
            return
        }
        glHandler.post {
            if (released.get() || !hasReceivedFrame) {
                onFrame(null)
                return@post
            }
            try {
                EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
                surfaceTexture?.let { st ->
                    try {
                        st.updateTexImage()
                        st.getTransformMatrix(texMatrix)
                    } catch (_: Exception) {}
                }

                GLES20.glViewport(0, 0, captureWidth, captureHeight)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                GLES20.glUseProgram(programId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
                GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)

                val vb = vertexBuffer ?: run {
                    onFrame(null)
                    return@post
                }
                vb.position(0)
                GLES20.glEnableVertexAttribArray(aPositionLoc)
                GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vb)

                vb.position(2)
                GLES20.glEnableVertexAttribArray(aTexCoordLoc)
                GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vb)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(aPositionLoc)
                GLES20.glDisableVertexAttribArray(aTexCoordLoc)

                val pb = pixelBuffer ?: run {
                    onFrame(null)
                    return@post
                }
                pb.rewind()
                GLES20.glReadPixels(0, 0, captureWidth, captureHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pb)
                pb.rewind()

                val bmp = Bitmap.createBitmap(captureWidth, captureHeight, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(pb)
                onFrame(bmp)
            } catch (e: Exception) {
                Log.w(TAG, "captureFrame error: ${e.message}")
                onFrame(null)
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        val latch = CountDownLatch(1)
        glHandler.post {
            try {
                surface?.release()
                surface = null
                surfaceTexture?.setOnFrameAvailableListener(null)
                surfaceTexture?.release()
                surfaceTexture = null
                if (oesTexId != 0) {
                    GLES20.glDeleteTextures(1, intArrayOf(oesTexId), 0)
                    oesTexId = 0
                }
                if (programId != 0) {
                    GLES20.glDeleteProgram(programId)
                    programId = 0
                }
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
                eglSurface = EGL14.EGL_NO_SURFACE
                eglContext = EGL14.EGL_NO_CONTEXT
                eglDisplay = EGL14.EGL_NO_DISPLAY
            } catch (_: Exception) {
            } finally {
                latch.countDown()
            }
        }
        try {
            latch.await(1500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {}
        glThread.quitSafely()
    }
}
