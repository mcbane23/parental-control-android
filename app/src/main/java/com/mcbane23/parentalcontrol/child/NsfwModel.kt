package com.mcbane23.parentalcontrol.child

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The picture check: a small image model that runs on the phone itself, so nothing that is
 * on screen is sent anywhere.
 *
 * The model is NSFWJS "MobileNetV2 Mid" by Infinite Red (MIT licence), converted to
 * TensorFlow Lite with tools/nsfw-model/convert.py. It takes a 224 x 224 RGB picture with
 * values from 0 to 1 and answers five chances, in the order of
 * [com.mcbane23.parentalcontrol.data.ImageVerdict]: drawing, hentai, neutral, porn, sexy.
 */
class NsfwModel private constructor(private val interpreter: Interpreter) : Closeable {
    private val input: ByteBuffer = ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(CLASSES) }
    private val pixels = IntArray(SIZE * SIZE)

    /** @param picture exactly [SIZE] x [SIZE] */
    @Synchronized
    fun classify(picture: Bitmap): FloatArray {
        picture.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        input.rewind()
        for (color in pixels) {
            input.putFloat(((color shr 16) and 0xFF) / 255f)
            input.putFloat(((color shr 8) and 0xFF) / 255f)
            input.putFloat((color and 0xFF) / 255f)
        }
        input.rewind()
        interpreter.run(input, output)
        return output[0].copyOf()
    }

    @Synchronized
    override fun close() = interpreter.close()

    companion object {
        const val SIZE = 224
        private const val CLASSES = 5
        private const val ASSET = "nsfw_mobilenet_v2.tflite"

        /** Null when the model cannot be loaded on this phone; the picture check is then skipped. */
        fun load(context: Context): NsfwModel? = runCatching {
            val buffer = context.assets.openFd(ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
            NsfwModel(Interpreter(buffer, Interpreter.Options().setNumThreads(2)))
        }.getOrNull()
    }
}
