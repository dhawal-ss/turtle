package com.metrolist.android.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.inspector.MediaExtractorCompat
import java.io.EOFException
import java.nio.ByteBuffer

/**
 * Turtle: reads a stored song from start to end the way the player does, without playing it (behavior patch #105 in
 * `turtle/HOOKS.md`). A file that can't be opened right now is not a damaged file: a card can be out, a permission gone.
 */
internal enum class TurtleAudioCheck {
    PLAYS,
    DAMAGED,
    OUT_OF_REACH,
    ;

    companion object {
        @OptIn(UnstableApi::class)
        fun of(
            context: Context,
            uri: Uri,
        ): TurtleAudioCheck {
            // The inspector takes an error for the end of the file, so the one that ended it is kept here.
            var failure: Exception? = null
            val all = DefaultExtractorsFactory()
            val watched =
                object : ExtractorsFactory {
                    override fun createExtractors() = all.createExtractors().watched { failure = it }

                    override fun createExtractors(
                        uri: Uri,
                        responseHeaders: Map<String, List<String>>,
                    ) = all.createExtractors(uri, responseHeaders).watched { failure = it }
                }
            val extractor = MediaExtractorCompat(watched, DefaultDataSource.Factory(context))
            return try {
                extractor.setDataSource(uri, 0L)
                val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString("mime")?.startsWith("audio/") == true }
                if (track == null) return DAMAGED
                extractor.selectTrack(track)
                var buffer = ByteBuffer.allocate(64 * 1024)
                var samples = 0
                while (true) {
                    val size = extractor.sampleSize.toInt()
                    if (size < 0) break
                    if (buffer.capacity() < size) buffer = ByteBuffer.allocate(size)
                    buffer.clear()
                    if (extractor.readSampleData(buffer, 0) < 0) break
                    samples++
                    if (!extractor.advance()) break
                }
                failure?.let(::says) ?: if (samples > 0) PLAYS else DAMAGED
            } catch (e: Exception) {
                says(e)
            } finally {
                extractor.release()
            }
        }

        private fun says(error: Exception): TurtleAudioCheck {
            val causes = generateSequence<Throwable>(error) { it.cause?.takeUnless { cause -> cause === it } }
            // Its own index points past the end: the file was cut off.
            val tooShort = causes.any { it is DataSourceException && it.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE }
            return if (tooShort || causes.any { it is ParserException || it is EOFException }) DAMAGED else OUT_OF_REACH
        }

        @OptIn(UnstableApi::class)
        private fun Array<Extractor>.watched(onError: (Exception) -> Unit): Array<Extractor> =
            Array(size) { i ->
                val real = this[i]
                object : Extractor by real {
                    override fun read(
                        input: ExtractorInput,
                        seekPosition: PositionHolder,
                    ): Int =
                        try {
                            real.read(input, seekPosition)
                        } catch (e: Exception) {
                            onError(e)
                            throw e
                        }

                    override fun getSniffFailureDetails() = real.sniffFailureDetails

                    override fun getUnderlyingImplementation() = real.underlyingImplementation
                }
            }
    }
}
