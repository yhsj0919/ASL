package dev.alr.graphics.protocol

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FilterInputStream

class RfbClientTest {
    @Test fun backgroundViewerStopsRequestingFramesAndResumesWithAFullFrame() {
        val output = ByteArrayOutputStream()
        val client = RfbClient(ByteArrayInputStream(server {
            writeByte(0); writeByte(0); writeShort(0)
        }), output, Sink())
        client.handshake()
        client.setUpdatesEnabled(false)
        val before = output.size()
        client.readMessage()
        assertEquals(before, output.size())
        client.setUpdatesEnabled(true)
        assertEquals(before + 10, output.size())
        assertEquals(listOf(3, 0), output.toByteArray().takeLast(10).take(2).map { it.toInt() })
    }
    @Test fun cursorMaskAndPositionDoNotConsumeTheFollowingMessage() {
        var cursor = intArrayOf()
        var position = Pair(-1, -1)
        val sink = object : FrameSink {
            override fun resize(width: Int, height: Int) = Unit
            override fun pixels(x: Int, y: Int, width: Int, height: Int, argb: IntArray) = Unit
            override fun cursor(width: Int, height: Int, hotX: Int, hotY: Int, argb: IntArray) {
                assertEquals(1, hotX)
                cursor = argb
            }
            override fun pointerPosition(x: Int, y: Int) { position = x to y }
        }
        val data = server {
            writeByte(0); writeByte(0); writeShort(2)
            writeShort(1); writeShort(0); writeShort(2); writeShort(1); writeInt(-239)
            write(byteArrayOf(0x33, 0x22, 0x11, 0, 0, 0, 0, 0)); writeByte(0x80)
            writeShort(1); writeShort(1); writeShort(0); writeShort(0); writeInt(-232)
            writeByte(2)
        }
        val client = RfbClient(ByteArrayInputStream(data), ByteArrayOutputStream(), sink)
        client.handshake(); client.readMessage(); client.readMessage()
        assertArrayEquals(intArrayOf(0xff112233.toInt(), 0), cursor)
        assertEquals(1 to 1, position)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedCursorIsRejectedBeforeAllocation() {
        val client = RfbClient(ByteArrayInputStream(server {
            writeByte(0); writeByte(0); writeShort(1)
            writeShort(0); writeShort(0); writeShort(65535); writeShort(65535); writeInt(-239)
        }), ByteArrayOutputStream(), Sink())
        client.handshake(); client.readMessage()
    }
    @Test fun stripDecodingKeepsEveryRowAndTheNextMessageAligned() {
        val rows = mutableListOf<Int>()
        val sink = object : FrameSink {
            override fun resize(width: Int, height: Int) = Unit
            override fun pixels(x: Int, y: Int, width: Int, height: Int, argb: IntArray) {
                assertEquals(rows.size, y)
                rows.addAll(argb.map { it and 255 })
            }
        }
        val data = server(1, 130) {
            writeByte(0); writeByte(0); writeShort(1)
            writeShort(0); writeShort(0); writeShort(1); writeShort(130); writeInt(0)
            repeat(130) { writeByte(it); writeByte(0); writeByte(0); writeByte(0) }
            writeByte(2)
        }
        val client = RfbClient(ByteArrayInputStream(data), ByteArrayOutputStream(), sink)
        client.handshake(); client.readMessage(); client.readMessage()
        assertEquals((0 until 130).toList(), rows)
    }
    @Test fun nativeTabletResolutionIsNotReducedToPreviewSize() {
        val sink = Sink()
        val output = ByteArrayOutputStream()
        val client = RfbClient(ByteArrayInputStream(server(3408, 2010)), output, sink)
        client.handshake()
        assertEquals(3408, client.width)
        assertEquals(2010, client.height)
        client.resize(3408, 2010)
        val request = output.toByteArray().takeLast(24).map { it.toInt() and 255 }
        assertEquals(listOf(251, 0, 13, 80, 7, 218, 1, 0), request.take(8))
    }
    private class Sink : FrameSink {
        var width = 0
        var pixels = intArrayOf()
        override fun resize(width: Int, height: Int) { this.width = width }
        override fun pixels(x: Int, y: Int, width: Int, height: Int, argb: IntArray) { pixels = argb }
    }
    private fun server(w: Int = 2, h: Int = 2, frame: DataOutputStream.() -> Unit = {}): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeBytes("RFB 003.008\n"); writeByte(1); writeByte(1); writeInt(0)
            writeShort(w); writeShort(h); write(ByteArray(16)); writeInt(0)
            frame()
        }
        return bytes.toByteArray()
    }
    @Test fun fragmentedTransportStillDecodesLittleEndianColor() {
        val data = server {
            writeByte(0); writeByte(0); writeShort(1)
            writeShort(0); writeShort(0); writeShort(1); writeShort(1); writeInt(0)
            write(byteArrayOf(0x33, 0x22, 0x11, 0))
        }
        val fragmented = object : FilterInputStream(ByteArrayInputStream(data)) {
            override fun read(bytes: ByteArray, off: Int, len: Int) = super.read(bytes, off, minOf(1, len))
        }
        val sink = Sink()
        val client = RfbClient(fragmented, ByteArrayOutputStream(), sink)
        client.handshake(); client.readMessage()
        assertArrayEquals(intArrayOf(0xff112233.toInt()), sink.pixels)
    }
    @Test(expected = IllegalArgumentException::class)
    fun serverCannotAllocateUnboundedFramebuffers() {
        RfbClient(ByteArrayInputStream(server(65535, 65535)), ByteArrayOutputStream(), Sink()).handshake()
    }
    @Test(expected = IllegalArgumentException::class)
    fun rectanglesOutsideTheCurrentFrameAreRejected() {
        val client = RfbClient(ByteArrayInputStream(server {
            writeByte(0); writeByte(0); writeShort(1)
            writeShort(2); writeShort(0); writeShort(1); writeShort(1); writeInt(0)
        }), ByteArrayOutputStream(), Sink())
        client.handshake(); client.readMessage()
    }
    @Test fun extendedResizeUpdatesBoundsBeforeFollowingPixels() {
        val sink = Sink()
        val client = RfbClient(ByteArrayInputStream(server {
            writeByte(0); writeByte(0); writeShort(2)
            writeShort(0); writeShort(0); writeShort(3); writeShort(2); writeInt(-308)
            writeByte(1); write(ByteArray(19))
            writeShort(2); writeShort(0); writeShort(1); writeShort(1); writeInt(0)
            write(byteArrayOf(0, 0, 0x7f, 0))
        }), ByteArrayOutputStream(), sink)
        client.handshake(); client.readMessage()
        assertEquals(3, sink.width)
        assertArrayEquals(intArrayOf(0xff7f0000.toInt()), sink.pixels)
    }
}
