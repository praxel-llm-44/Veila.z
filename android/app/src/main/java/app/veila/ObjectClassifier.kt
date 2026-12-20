package app.veila

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Second on-device image model: MobileNetV3 (ImageNet, 1000 classes, Apache 2.0).
 * Veila only reads the groups it cares about: weapons, alcohol, swimwear/underwear
 * and slot machines. Runs fully offline, ~20 ms per image on a modern phone.
 */
class ObjectClassifier(context: Context) {

    private val interpreter: Interpreter
    private val input = ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(1000) }
    private val pixels = IntArray(SIZE * SIZE)

    init {
        val fd = context.assets.openFd("objects.tflite")
        val model = FileInputStream(fd.fileDescriptor).channel
            .map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    }

    @Synchronized
    fun classify(bitmap: Bitmap): Verdicts.Objects {
        val scaled = Bitmap.createScaledBitmap(bitmap, SIZE, SIZE, true)
        scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        if (scaled !== bitmap) scaled.recycle()
        input.rewind()
        for (p in pixels) {
            input.putFloat(((p shr 16) and 0xFF) / 255f)
            input.putFloat(((p shr 8) and 0xFF) / 255f)
            input.putFloat((p and 0xFF) / 255f)
        }
        input.rewind()
        interpreter.run(input, output)
        val o = output[0]
        fun sum(ids: IntArray) = ids.fold(0f) { acc, i -> acc + o[i] }
        var best = 0
        for (i in o.indices) if (o[i] > o[best]) best = i
        return Verdicts.Objects(
            // A soldier's uniform alone is weak evidence; a visible gun is strong.
            weapons = sum(WEAPONS) + 0.5f * o[MILITARY_UNIFORM],
            alcohol = sum(ALCOHOL),
            swimwear = sum(SWIMWEAR),
            gambling = o[SLOT_MACHINE],
            top = groupOf(best),
        )
    }

    fun close() = interpreter.close()

    companion object {
        const val SIZE = 224
        // ImageNet class ids.
        private val WEAPONS = intArrayOf(413, 763, 764, 597, 471, 657, 744, 465, 847) // assault rifle, revolver, rifle, holster, cannon, missile, projectile, bulletproof vest, tank
        private const val MILITARY_UNIFORM = 652
        private val ALCOHOL = intArrayOf(440, 441, 901, 907, 966, 503) // beer bottle, beer glass, whiskey jug, wine bottle, red wine, cocktail shaker
        private val SWIMWEAR = intArrayOf(445, 459, 638, 639, 842, 655) // bikini, brassiere, maillot x2, swimming trunks, miniskirt
        private const val SLOT_MACHINE = 800

        /** The group an ImageNet class belongs to, or "". */
        fun groupOf(id: Int) = when (id) {
            in WEAPONS, MILITARY_UNIFORM -> "weapons"
            in ALCOHOL -> "alcohol"
            in SWIMWEAR -> "swimwear"
            SLOT_MACHINE -> "gambling"
            else -> ""
        }
    }
}
