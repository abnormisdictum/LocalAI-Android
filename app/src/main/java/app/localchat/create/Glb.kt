package app.localchat.create

import android.opengl.Matrix
import androidx.compose.runtime.getValue
import app.localchat.core.all
import app.localchat.core.objects
import app.localchat.core.tr
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.flow.filter
import org.json.JSONObject

/** A part of a 3D object: three corners make a side. [spots] says where in the [picture] each corner is; without one the part has its [colour]. */
class Shape(val corners: FloatArray, val normals: FloatArray, val spots: FloatArray?, val sides: IntArray, val colour: FloatArray, val picture: ByteArray?)

/** A 3D object, moved and scaled to fit into a ball of size 1 around the middle. */
class Glb(val shapes: List<Shape>) {
    val sides get() = shapes.sumOf { it.sides.size / 3 }

    companion object {
        private const val MAGIC = 0x46546C67
        private const val JSON = 0x4E4F534A
        private const val TRIANGLES = 4
        private val WIDTHS = mapOf("SCALAR" to 1, "VEC2" to 2, "VEC3" to 3, "VEC4" to 4)

        /** The object in [file], a binary glTF. Everything it needs must be inside it: nothing is ever fetched. */
        fun read(file: ByteArray): Glb {
            val bytes = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
            check(file.size > 20 && bytes.getInt(0) == MAGIC && bytes.getInt(16) == JSON) { tr("This isn't a 3D object the app can show.") }
            val length = bytes.getInt(12)
            val json = JSONObject(String(file, 20, length))
            val start = 20 + length + 8 // after the header of the second part
            check(start <= file.size) { tr("This 3D object is empty.") }
            return fit(Reader(json, bytes, start).shapes())
        }

        /** In the middle, and as large as fits. */
        private fun fit(shapes: List<Shape>): Glb {
            check(shapes.any { it.corners.isNotEmpty() }) { tr("There is nothing to show in this 3D object.") }
            val low = FloatArray(3) { axis -> shapes.minOf { shape -> shape.corners.filterIndexed { at, _ -> at % 3 == axis }.minOrNull() ?: Float.MAX_VALUE } }
            val high = FloatArray(3) { axis -> shapes.maxOf { shape -> shape.corners.filterIndexed { at, _ -> at % 3 == axis }.maxOrNull() ?: -Float.MAX_VALUE } }
            val size = sqrt((0..2).sumOf { ((high[it] - low[it]) / 2.0).let { half -> half * half } }).toFloat().coerceAtLeast(1e-6f)
            shapes.forEach { shape -> shape.corners.indices.forEach { shape.corners[it] = (shape.corners[it] - (low[it % 3] + high[it % 3]) / 2) / size } }
            return Glb(shapes)
        }
    }

    private class Reader(private val json: JSONObject, private val bytes: ByteBuffer, private val start: Int) {
        private val nodes = json.objects("nodes")
        private val meshes = json.objects("meshes")
        private val accessors = json.objects("accessors")
        private val views = json.objects("bufferViews")

        fun shapes(): List<Shape> {
            val scene = json.objects("scenes").getOrNull(json.optInt("scene"))?.optJSONArray("nodes")
            val roots = scene?.let { list -> List(list.length(), list::getInt) } ?: nodes.indices.toList()
            val still = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
            return if (nodes.isEmpty()) meshes.flatMap { mesh(it, still) } else roots.flatMap { node(it, still, 0) }
        }

        private fun node(index: Int, parent: FloatArray, depth: Int): List<Shape> {
            val node = nodes.getOrNull(index)?.takeIf { depth < DEEPEST } ?: return emptyList()
            val place = FloatArray(16).also { Matrix.multiplyMM(it, 0, parent, 0, place(node), 0) }
            val own = if (node.has("mesh")) meshes.getOrNull(node.getInt("mesh"))?.let { mesh(it, place) }.orEmpty() else emptyList()
            val children = node.optJSONArray("children")
            return own + List(children?.length() ?: 0) { children!!.getInt(it) }.flatMap { node(it, place, depth + 1) }
        }

        /** Where a node is: its matrix, or its move, turn and size together. */
        private fun place(node: JSONObject): FloatArray {
            node.optJSONArray("matrix")?.let { return FloatArray(16) { at -> it.getDouble(at).toFloat() } }
            fun part(name: String, otherwise: FloatArray) = node.optJSONArray(name)?.let { FloatArray(otherwise.size) { at -> it.getDouble(at).toFloat() } } ?: otherwise
            val (x, y, z, w) = part("rotation", floatArrayOf(0f, 0f, 0f, 1f)).toList()
            val size = part("scale", floatArrayOf(1f, 1f, 1f))
            val move = part("translation", FloatArray(3))
            return floatArrayOf(
                (1 - 2 * (y * y + z * z)) * size[0], 2 * (x * y + z * w) * size[0], 2 * (x * z - y * w) * size[0], 0f,
                2 * (x * y - z * w) * size[1], (1 - 2 * (x * x + z * z)) * size[1], 2 * (y * z + x * w) * size[1], 0f,
                2 * (x * z + y * w) * size[2], 2 * (y * z - x * w) * size[2], (1 - 2 * (x * x + y * y)) * size[2], 0f,
                move[0], move[1], move[2], 1f,
            )
        }

        private fun mesh(mesh: JSONObject, place: FloatArray) = mesh.objects("primitives").filter { it.optInt("mode", TRIANGLES) == TRIANGLES }.mapNotNull { part ->
            val names = part.getJSONObject("attributes")
            val corners = if (names.has("POSITION")) numbers(names.getInt("POSITION")) else return@mapNotNull null
            val sides = if (part.has("indices")) indices(part.getInt("indices")) else IntArray(corners.size / 3) { it }
            check(sides.all { it in 0 until corners.size / 3 }) { tr("This 3D object is damaged.") }
            moved(corners, place, 1f)
            val normals = if (names.has("NORMAL")) numbers(names.getInt("NORMAL")).also { moved(it, place, 0f) } else facing(corners, sides)
            val material = json.objects("materials").getOrNull(part.optInt("material", -1))?.optJSONObject("pbrMetallicRoughness")
            val tint = material?.optJSONArray("baseColorFactor")
            val picture = material?.optJSONObject("baseColorTexture")?.let { picture(it.optInt("index")) }
            Shape(
                corners, normals, if (picture != null && names.has("TEXCOORD_0")) numbers(names.getInt("TEXCOORD_0")) else null, sides,
                FloatArray(3) { tint?.optDouble(it, 1.0)?.toFloat() ?: if (picture == null) 0.8f else 1f }, picture,
            )
        }

        private fun moved(points: FloatArray, place: FloatArray, whole: Float) {
            val to = FloatArray(4)
            for (at in points.indices step 3) {
                Matrix.multiplyMV(to, 0, place, 0, floatArrayOf(points[at], points[at + 1], points[at + 2], whole), 0)
                to.copyInto(points, at, 0, 3)
            }
        }

        /** Where each corner looks, from the sides around it. */
        private fun facing(corners: FloatArray, sides: IntArray): FloatArray {
            val normals = FloatArray(corners.size)
            for (side in 0 until sides.size - 2 step 3) {
                val (a, b, c) = List(3) { sides[side + it] * 3 }
                val one = FloatArray(3) { corners[b + it] - corners[a + it] }
                val two = FloatArray(3) { corners[c + it] - corners[a + it] }
                val across = FloatArray(3) { one[(it + 1) % 3] * two[(it + 2) % 3] - one[(it + 2) % 3] * two[(it + 1) % 3] }
                listOf(a, b, c).forEach { corner -> (0..2).forEach { normals[corner + it] += across[it] } }
            }
            return normals
        }

        private fun picture(texture: Int): ByteArray? {
            val asked = json.objects("textures").getOrNull(texture) ?: return null
            val source = asked.optJSONObject("extensions")?.optJSONObject("EXT_texture_webp")?.optInt("source") ?: asked.optInt("source")
            val view = json.objects("images").getOrNull(source)?.takeIf { it.has("bufferView") }?.let { views[it.getInt("bufferView")] } ?: return null
            return ByteArray(view.getInt("byteLength")).also { bytes.duplicate().position(start + view.optInt("byteOffset")).let { from -> (from as ByteBuffer).get(it) } }
        }

        /** The corners that make the sides. A float holds each exactly up to 16 million, far more than a phone can draw. */
        private fun indices(index: Int) = numbers(index).let { all -> IntArray(all.size) { all[it].toInt() } }

        /** All numbers of accessor [index], whatever they are stored as. */
        private fun numbers(index: Int): FloatArray {
            val accessor = accessors[index]
            val width = WIDTHS.getValue(accessor.getString("type"))
            val type = accessor.getInt("componentType")
            val size = when (type) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
            val view = views[accessor.getInt("bufferView")]
            val from = start + view.optInt("byteOffset") + accessor.optInt("byteOffset")
            val step = view.optInt("byteStride").takeIf { it > 0 } ?: (size * width)
            val whole = accessor.optBoolean("normalized")
            return FloatArray(accessor.getInt("count") * width) {
                val at = from + it / width * step + it % width * size
                when (type) {
                    5120 -> bytes.get(at) / if (whole) 127f else 1f
                    5121 -> (bytes.get(at).toInt() and 0xFF) / if (whole) 255f else 1f
                    5122 -> bytes.getShort(at) / if (whole) 32767f else 1f
                    5123 -> (bytes.getShort(at).toInt() and 0xFFFF) / if (whole) 65535f else 1f
                    5125 -> bytes.getInt(at).toFloat()
                    else -> bytes.getFloat(at)
                }
            }
        }
    }
}

/** Nodes deeper than this would only be there to keep the app busy. */
private const val DEEPEST = 32
