package app.veila

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Layer 2: on-device image classifier (MobileNetV2, 224x224, 5 classes:
 * drawing, hentai, neutral, porn, sexy). Runs fully offline.
 */
class NsfwClassifier(context: Context) {

    data class Scores(
        val drawing: Float,
        val hentai: Float,
        val neutral: Float,
        val porn: Float,
        val sexy: Float,
    ) {
        /** Probability the image shows explicit nudity or sexual acts. */
        val explicit: Float get() = porn + hentai
    }

    private val interpreter: Interpreter
    private val input = ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(5) }
    private val pixels = IntArray(SIZE * SIZE)

    init {
        val fd = context.assets.openFd("nsfw.tflite")
        val model = FileInputStream(fd.fileDescriptor).channel
            .map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    }

    @Synchronized
    fun classify(bitmap: Bitmap): Scores {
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
        return Scores(o[0], o[1], o[2], o[3], o[4])
    }

    fun close() = interpreter.close()

    companion object {
        const val SIZE = 224
    }
}
