package com.example.sunflix.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Gesichtserkennung für X-Ray – komplett auf dem Gerät, nichts verlässt das Handy:
 * 1. Gesichter im Standbild finden (ML Kit)
 * 2. Jedes Gesicht in einen „Fingerabdruck“ umrechnen (FaceNet, 512 Zahlen)
 * 3. Mit den Profilfotos der Besetzung vom Emby-Server vergleichen
 */
object FaceId {
    /** Liefert das aktuelle Standbild (vom Player gesetzt). */
    @Volatile var grabber: (suspend () -> Any?)? = null

    data class Match(val person: Person, val score: Float)

    private const val MODEL = "facenet_512.tflite"
    private const val SIZE = 160
    private const val THRESHOLD = 0.42f

    private var interpreter: Interpreter? = null
    private val refCache = ConcurrentHashMap<String, FloatArray>()
    private val detector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.06f)
                .build()
        )
    }

    fun available(context: Context): Boolean =
        runCatching { context.assets.list("")?.contains(MODEL) == true }.getOrDefault(false)

    @Synchronized
    private fun model(context: Context): Interpreter {
        interpreter?.let { return it }
        val bytes = context.assets.open(MODEL).use { it.readBytes() }
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        buf.rewind()
        return Interpreter(buf, Interpreter.Options().setNumThreads(4)).also { interpreter = it }
    }

    /** Wer ist im aktuellen Standbild zu sehen? Leer, wenn nichts sicher erkannt wurde. */
    suspend fun recognize(context: Context, client: EmbyClient, cast: List<Person>): List<Match> = withContext(Dispatchers.Default) {
        if (!available(context)) return@withContext emptyList()
        val frame = (grabber?.invoke() as? Bitmap)?.let { scaleDown(it, 1280) } ?: return@withContext emptyList()
        val faces = detect(frame)
        if (faces.isEmpty()) return@withContext emptyList()
        val net = model(context)
        val inFrame = faces.take(8).map { embed(net, crop(frame, it.boundingBox)) }

        val actors = cast.filter { it.imageTag != null && (it.type == "Actor" || it.type == "GuestStar") }.distinctBy { it.id }.take(40)
        val sem = Semaphore(6)
        val refs = coroutineScope {
            actors.map { p ->
                async { sem.withPermit { reference(context, client, net, p)?.let { p to it } } }
            }.awaitAll().filterNotNull()
        }

        // Beste Zuordnung: jedes Gesicht höchstens eine Person und umgekehrt
        val pairs = buildList {
            inFrame.forEachIndexed { i, e -> refs.forEach { (p, r) -> add(Triple(i, p, dot(e, r))) } }
        }.sortedByDescending { it.third }
        val usedFaces = HashSet<Int>()
        val usedPeople = HashSet<String>()
        buildList {
            for ((i, p, s) in pairs) {
                if (s < THRESHOLD) break
                if (i in usedFaces || p.id in usedPeople) continue
                usedFaces += i; usedPeople += p.id
                add(Match(p, s))
            }
        }
    }

    /** Fingerabdruck aus dem Profilfoto (wird auf dem Gerät gespeichert). */
    private suspend fun reference(context: Context, client: EmbyClient, net: Interpreter, p: Person): FloatArray? {
        val safeId = p.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeTag = (p.imageTag ?: "").replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val key = "${safeId}_${safeTag}"
        refCache[key]?.let { return it }
        val facesDir = File(context.filesDir, "faces").apply { mkdirs() }
        val file = File(facesDir, "$key.bin")
        if (file.exists() && file.length() == 512L * 4L) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes != null && bytes.size == 512 * 4) {
                val b = ByteBuffer.wrap(bytes)
                return FloatArray(512) { b.float }.also { refCache[key] = it }
            }
        }
        val photo = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(client.imageUrl(p.id, p.imageTag, maxHeight = 500)).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 15000
                try { c.inputStream.use { BitmapFactory.decodeStream(it) } } finally { c.disconnect() }
            }.getOrNull()
        } ?: return null
        val face = detect(photo).maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: return null
        val e = embed(net, crop(photo, face.boundingBox))
        val out = ByteBuffer.allocate(e.size * 4).apply { e.forEach { putFloat(it) } }
        runCatching {
            val tmp = File(facesDir, "$key.${java.util.UUID.randomUUID()}.tmp")
            tmp.writeBytes(out.array())
            if (!tmp.renameTo(file)) tmp.delete()
        }
        return e.also { refCache[key] = it }
    }

    private suspend fun detect(bmp: Bitmap): List<Face> = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
            .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
    }

    /** Gesicht mit etwas Rand ausschneiden. */
    private fun crop(bmp: Bitmap, box: Rect): Bitmap {
        val pad = (max(box.width(), box.height()) * 0.12f).toInt()
        val l = (box.left - pad).coerceIn(0, bmp.width - 1)
        val t = (box.top - pad).coerceIn(0, bmp.height - 1)
        val r = (box.right + pad).coerceIn(l + 1, bmp.width)
        val b = (box.bottom + pad).coerceIn(t + 1, bmp.height)
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(bmp, l, t, r - l, b - t), SIZE, SIZE, true)
    }

    /** FaceNet: Bild normieren, 512 Zahlen berechnen, auf Länge 1 bringen. */
    @Synchronized
    private fun embed(net: Interpreter, face: Bitmap): FloatArray {
        val px = IntArray(SIZE * SIZE)
        face.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val vals = FloatArray(px.size * 3)
        px.forEachIndexed { i, c ->
            vals[i * 3] = ((c shr 16) and 0xff).toFloat()
            vals[i * 3 + 1] = ((c shr 8) and 0xff).toFloat()
            vals[i * 3 + 2] = (c and 0xff).toFloat()
        }
        val mean = vals.average().toFloat()
        val std = max(sqrt(vals.fold(0.0) { a, v -> a + (v - mean) * (v - mean) } / vals.size).toFloat(), 1f / sqrt(vals.size.toFloat()))
        val input = ByteBuffer.allocateDirect(vals.size * 4).order(ByteOrder.nativeOrder())
        vals.forEach { input.putFloat((it - mean) / std) }
        input.rewind()
        val output = Array(1) { FloatArray(512) }
        net.run(input, output)
        val e = output[0]
        val norm = sqrt(e.fold(0f) { a, v -> a + v * v }).coerceAtLeast(1e-6f)
        return FloatArray(e.size) { e[it] / norm }
    }

    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    private fun scaleDown(b: Bitmap, maxW: Int): Bitmap =
        if (b.width <= maxW) b else Bitmap.createScaledBitmap(b, maxW, (b.height * maxW.toFloat() / b.width).toInt(), true)

    /** Standbild aus der Video-Fläche eines Players holen (SurfaceView oder TextureView). */
    suspend fun grabFrom(root: View): Bitmap? {
        val target = findVideoView(root) ?: return null
        if (target is TextureView) return withContext(Dispatchers.Main) { target.bitmap }
        val sv = target as SurfaceView
        if (sv.width <= 0 || sv.height <= 0 || !sv.holder.surface.isValid) return null
        val bmp = Bitmap.createBitmap(sv.width, sv.height, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(sv, bmp, { result ->
                    if (cont.isActive) cont.resume(if (result == PixelCopy.SUCCESS) bmp else null)
                }, Handler(Looper.getMainLooper()))
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    private fun findVideoView(v: View): View? {
        var best: View? = null
        fun walk(x: View) {
            if ((x is SurfaceView || x is TextureView) && x.width * x.height > (best?.let { it.width * it.height } ?: 0)) best = x
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
        return best
    }
}
