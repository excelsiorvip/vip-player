package com.vipplayer.app.background

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Call
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * Live TV pause: while the player is paused the channel keeps being saved to a
 * file in the app's cache, and playback continues from that file, so you can
 * resume, rewind and fast-forward up to the live point. Only one connection to
 * the provider is used (the player itself reads the local file).
 */
object Timeshift {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var call: Call? = null

    @Volatile var file: File? = null
        private set

    @Volatile var written = 0L
        private set

    @Volatile var writing = false
        private set

    @Volatile var error: String? = null
        private set

    private var startedAt = 0L
    private var cap = 0L

    val active: Boolean get() = file != null

    /** Average bytes per millisecond of the saved stream (0 until there is enough data). */
    val bytesPerMs: Double
        get() {
            val ms = (if (writing) System.currentTimeMillis() else lastWriteAt) - startedAt
            return if (ms > 3_000 && written > 0) written.toDouble() / ms else 0.0
        }

    private var lastWriteAt = 0L

    /** Saved duration in ms (estimate). */
    val savedMs: Long get() = if (bytesPerMs > 0) (written / bytesPerMs).toLong() else 0L

    fun start(ctx: Context, url: String) {
        stop()
        val dir = File(ctx.cacheDir, "timeshift").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "live-${System.currentTimeMillis()}.ts")
        f.createNewFile()
        // Keep at most 4 GB, and always leave 500 MB free on the device.
        cap = minOf(4L shl 30, (dir.usableSpace - (500L shl 20)).coerceAtLeast(64L shl 20))
        file = f
        written = 0
        error = null
        writing = true
        startedAt = System.currentTimeMillis()
        lastWriteAt = startedAt
        job = scope.launch {
            try {
                FileOutputStream(f).use { raw ->
                    val counting = object : OutputStream() {
                        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            if (written + len > cap) throw IOException("Pause storage full")
                            raw.write(b, off, len)
                            written += len
                            lastWriteAt = System.currentTimeMillis()
                        }
                    }
                    StreamCopier { call = it }.copy(url, Long.MAX_VALUE, counting)
                }
            } catch (e: CancellationException) {
                // stopped
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                writing = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        call?.cancel()
        job = null
        call = null
        writing = false
        file?.delete()
        file = null
        written = 0
    }

    /** Byte offset in the file for a point [msFromStart] after saving started, on a TS packet boundary. */
    fun offsetFor(msFromStart: Long): Long {
        val r = bytesPerMs
        if (r <= 0) return 0
        val raw = (msFromStart * r).toLong().coerceIn(0, (written - 188 * 64).coerceAtLeast(0))
        return raw - raw % 188
    }

    fun msAt(offset: Long): Long {
        val r = bytesPerMs
        return if (r > 0) (offset / r).toLong() else 0L
    }
}

/**
 * Reads the timeshift file from [base], waiting for more data while it is
 * still being written (the file grows), so playback can reach the live point.
 */
@OptIn(UnstableApi::class)
class GrowingFileDataSource(private val file: File, private val base: Long) : BaseDataSource(false) {
    class Factory(private val file: File, private val base: Long) : DataSource.Factory {
        override fun createDataSource(): DataSource = GrowingFileDataSource(file, base)
    }

    private var raf: RandomAccessFile? = null
    private var uri: Uri? = null
    private var pos = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        raf = RandomAccessFile(file, "r")
        pos = base + dataSpec.position
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val f = raf ?: throw IOException("Closed")
        var waited = 0
        while (true) {
            val available = f.length() - pos
            if (available > 0) {
                f.seek(pos)
                val n = f.read(buffer, offset, minOf(length.toLong(), available).toInt())
                if (n > 0) {
                    pos += n
                    bytesTransferred(n)
                    return n
                }
            }
            if (!Timeshift.writing || Timeshift.file != file) return C.RESULT_END_OF_INPUT
            // At the live point: wait for the next bytes (give up after 20 s with nothing).
            if (waited > 20_000) return C.RESULT_END_OF_INPUT
            try {
                Thread.sleep(40)
            } catch (e: InterruptedException) {
                throw java.io.InterruptedIOException()
            }
            waited += 40
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        raf?.close()
        raf = null
        if (uri != null) {
            uri = null
            transferEnded()
        }
    }
}
