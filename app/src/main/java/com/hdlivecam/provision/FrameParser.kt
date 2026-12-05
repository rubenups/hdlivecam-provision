package com.hdlivecam.provision

/**
 * Enmarca lo que llega por TCP.
 *
 * Cada mensaje: 23 00 | cat(1) | sub(1) | longitud_total(BE16) | canal(BE16) | cuerpo...
 *   - longitud_total = longitud TOTAL del mensaje (cabecera incluida).
 *   - cuerpo = bytes desde el offset 8 hasta longitud_total.
 * Se resincroniza buscando los bytes 23 00.
 */
class FrameParser {

    private var buf = ByteArray(0)

    data class Frame(val cat: Int, val sub: Int, val body: ByteArray)

    fun append(data: ByteArray, len: Int) {
        if (len <= 0) return
        val nb = ByteArray(buf.size + len)
        System.arraycopy(buf, 0, nb, 0, buf.size)
        System.arraycopy(data, 0, nb, buf.size, len)
        buf = nb
    }

    /** Extrae todos los mensajes completos disponibles ahora mismo. */
    fun drain(): List<Frame> {
        val out = ArrayList<Frame>()
        while (true) {
            val i = indexOf2300(buf)
            if (i < 0) {
                // No hay marca: conserva como mucho el último byte (podría ser un 0x23 a medias).
                if (buf.size > 1) buf = buf.copyOfRange(buf.size - 1, buf.size)
                break
            }
            if (buf.size - i < 8) {
                if (i > 0) buf = buf.copyOfRange(i, buf.size)
                break
            }
            val total = CameraProtocol.getBE16(buf, i + 4)
            if (total < 8 || buf.size - i < total) {
                if (i > 0) buf = buf.copyOfRange(i, buf.size)
                break
            }
            val cat = buf[i + 2].toInt() and 0xFF
            val sub = buf[i + 3].toInt() and 0xFF
            val body = buf.copyOfRange(i + 8, i + total)
            out.add(Frame(cat, sub, body))
            buf = buf.copyOfRange(i + total, buf.size)
        }
        return out
    }

    private fun indexOf2300(b: ByteArray): Int {
        var i = 0
        while (i + 1 < b.size) {
            if (b[i].toInt() and 0xFF == 0x23 && b[i + 1].toInt() and 0xFF == 0x00) return i
            i++
        }
        return -1
    }
}
