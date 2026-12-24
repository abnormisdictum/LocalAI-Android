package app.localchat.create

import android.graphics.BitmapFactory
import android.opengl.GLES20.GL_ARRAY_BUFFER
import android.opengl.GLES20.GL_CLAMP_TO_EDGE
import android.opengl.GLES20.GL_COLOR_BUFFER_BIT
import android.opengl.GLES20.GL_DEPTH_BUFFER_BIT
import android.opengl.GLES20.GL_DEPTH_TEST
import android.opengl.GLES20.GL_ELEMENT_ARRAY_BUFFER
import android.opengl.GLES20.GL_FLOAT
import android.opengl.GLES20.GL_FRAGMENT_SHADER
import android.opengl.GLES20.GL_LINEAR
import android.opengl.GLES20.GL_STATIC_DRAW
import android.opengl.GLES20.GL_TEXTURE_2D
import android.opengl.GLES20.GL_TEXTURE_MAG_FILTER
import android.opengl.GLES20.GL_TEXTURE_MIN_FILTER
import android.opengl.GLES20.GL_TEXTURE_WRAP_S
import android.opengl.GLES20.GL_TEXTURE_WRAP_T
import android.opengl.GLES20.GL_TRIANGLES
import android.opengl.GLES20.GL_UNSIGNED_INT
import android.opengl.GLES20.GL_VERTEX_SHADER
import android.opengl.GLES20.glAttachShader
import android.opengl.GLES20.glBindBuffer
import android.opengl.GLES20.glBindTexture
import android.opengl.GLES20.glBufferData
import android.opengl.GLES20.glClear
import android.opengl.GLES20.glClearColor
import android.opengl.GLES20.glCompileShader
import android.opengl.GLES20.glCreateProgram
import android.opengl.GLES20.glCreateShader
import android.opengl.GLES20.glDrawElements
import android.opengl.GLES20.glEnable
import android.opengl.GLES20.glEnableVertexAttribArray
import android.opengl.GLES20.glGenBuffers
import android.opengl.GLES20.glGenTextures
import android.opengl.GLES20.glGetAttribLocation
import android.opengl.GLES20.glGetUniformLocation
import android.opengl.GLES20.glLinkProgram
import android.opengl.GLES20.glShaderSource
import android.opengl.GLES20.glTexParameteri
import android.opengl.GLES20.glUniform1f
import android.opengl.GLES20.glUniform3fv
import android.opengl.GLES20.glUniformMatrix4fv
import android.opengl.GLES20.glUseProgram
import android.opengl.GLES20.glVertexAttribPointer
import android.opengl.GLES20.glViewport
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.localchat.chat.Part
import app.localchat.core.tr
import app.localchat.files.what
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlinx.coroutines.flow.map

/** Shows the 3D [glb]: a finger turns it, two bring it closer. */
@Composable
fun ModelView(glb: Glb, modifier: Modifier = Modifier) {
    var view by remember { mutableStateOf<GLSurfaceView?>(null) }
    val painter = remember(glb) { Painter(glb) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { view?.onPause() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { view?.onResume() }
    AndroidView(
        factory = { context ->
            GLSurfaceView(context).apply {
                setEGLContextClientVersion(2)
                setEGLConfigChooser(8, 8, 8, 0, 16, 0)
                setRenderer(painter)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                view = this
            }
        },
        modifier = modifier.semantics { contentDescription = tr("3D object") }.pointerInput(painter) {
            detectTransformGestures { _, pan, zoom, _ ->
                painter.turn(pan.x / size.width * 180, pan.y / size.height * 180, zoom)
                view?.requestRender()
            }
        },
    )
}

/** Draws a [glb] with one light beside the eye. */
private class Painter(private val glb: Glb) : GLSurfaceView.Renderer {
    @Volatile private var across = 25f
    @Volatile private var up = 15f
    @Volatile private var close = 1f
    private var width = 1
    private var height = 1
    private var program = 0
    private var parts = emptyList<Part>()

    /** A [Shape] as the graphics chip has it: [count] corners in the buffer [data], with the picture [texture] (0 for none). */
    private class Part(val data: Int, val sides: Int, val count: Int, val texture: Int, val colour: FloatArray)

    fun turn(byX: Float, byY: Float, zoom: Float) {
        across += byX
        up = (up + byY).coerceIn(-90f, 90f)
        close = (close * zoom).coerceIn(0.5f, 5f)
    }

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        program = glCreateProgram().also { made ->
            listOf(GL_VERTEX_SHADER to CORNER, GL_FRAGMENT_SHADER to POINT).forEach { (kind, code) ->
                glAttachShader(made, glCreateShader(kind).also { glShaderSource(it, code); glCompileShader(it) })
            }
            glLinkProgram(made)
        }
        glEnable(GL_DEPTH_TEST)
        parts = glb.shapes.map(::load)
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        this.width = width
        this.height = height
        glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(unused: GL10?) {
        glClearColor(BACK, BACK, BACK, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glUseProgram(program)
        val turned = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.rotateM(it, 0, up, 1f, 0f, 0f); Matrix.rotateM(it, 0, across, 0f, 1f, 0f) }
        val seen = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 0f, -3f) }.let { moved -> FloatArray(16).also { Matrix.multiplyMM(it, 0, moved, 0, turned, 0) } }
        // The narrower side of the screen decides how large the object is.
        val narrow = minOf(1f, width.toFloat() / height)
        val lens = FloatArray(16).also { Matrix.perspectiveM(it, 0, Math.toDegrees(2 * kotlin.math.atan(0.36 / narrow / close)).toFloat(), width.toFloat() / height, 0.5f, 6f) }
        val whole = FloatArray(16).also { Matrix.multiplyMM(it, 0, lens, 0, seen, 0) }
        glUniformMatrix4fv(glGetUniformLocation(program, "whole"), 1, false, whole, 0)
        glUniformMatrix4fv(glGetUniformLocation(program, "turned"), 1, false, turned, 0)
        parts.forEach(::draw)
    }

    private fun draw(part: Part) {
        glBindBuffer(GL_ARRAY_BUFFER, part.data)
        val _ = listOf("corner" to 3, "normal" to 3, "spot" to 2).fold(0) { from, (name, width) ->
            glGetAttribLocation(program, name).takeIf { it >= 0 }?.let { at ->
                glEnableVertexAttribArray(at)
                glVertexAttribPointer(at, width, GL_FLOAT, false, EACH * 4, from * 4)
            }
            from + width
        }
        glBindTexture(GL_TEXTURE_2D, part.texture)
        glUniform1f(glGetUniformLocation(program, "pictured"), if (part.texture == 0) 0f else 1f)
        glUniform3fv(glGetUniformLocation(program, "colour"), 1, part.colour, 0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, part.sides)
        glDrawElements(GL_TRIANGLES, part.count, GL_UNSIGNED_INT, 0)
    }

    private fun load(shape: Shape): Part {
        val count = shape.corners.size / 3
        val data = ByteBuffer.allocateDirect(count * EACH * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        repeat(count) { at ->
            data.put(shape.corners, at * 3, 3).put(shape.normals, at * 3, 3)
            if (shape.spots == null) data.put(0f).put(0f) else data.put(shape.spots, at * 2, 2)
        }
        val sides = ByteBuffer.allocateDirect(shape.sides.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(shape.sides)
        val names = IntArray(2).also { glGenBuffers(2, it, 0) }
        glBindBuffer(GL_ARRAY_BUFFER, names[0])
        glBufferData(GL_ARRAY_BUFFER, count * EACH * 4, data.rewind(), GL_STATIC_DRAW)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, names[1])
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, shape.sides.size * 4, sides.rewind(), GL_STATIC_DRAW)
        return Part(names[0], names[1], shape.sides.size, if (shape.spots == null) 0 else texture(shape.picture), shape.colour)
    }

    private fun texture(picture: ByteArray?): Int {
        val image = picture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: return 0
        val name = IntArray(1).also { glGenTextures(1, it, 0) }[0]
        glBindTexture(GL_TEXTURE_2D, name)
        listOf(GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR, GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE).forEach { (what, how) -> glTexParameteri(GL_TEXTURE_2D, what, how) }
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0)
        image.recycle()
        return name
    }

    private companion object {
        /** Numbers for each corner: where it is, where it looks, and its spot in the picture. */
        const val EACH = 8
        const val BACK = 0.9f

        const val CORNER = """
            uniform mat4 whole; uniform mat4 turned;
            attribute vec3 corner; attribute vec3 normal; attribute vec2 spot;
            varying vec3 looks; varying vec2 at;
            void main() { gl_Position = whole * vec4(corner, 1.0); looks = mat3(turned) * normal; at = spot; }
        """
        const val POINT = """
            precision mediump float;
            uniform sampler2D picture; uniform float pictured; uniform vec3 colour;
            varying vec3 looks; varying vec2 at;
            void main() {
                float light = 0.45 + 0.55 * abs(dot(normalize(looks), normalize(vec3(0.3, 0.5, 1.0))));
                gl_FragColor = vec4(mix(vec3(1.0), texture2D(picture, at).rgb, pictured) * colour * light, 1.0);
            }
        """
    }
}
