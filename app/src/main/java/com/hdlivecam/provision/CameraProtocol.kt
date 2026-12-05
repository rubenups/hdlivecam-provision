package com.hdlivecam.provision

import java.nio.charset.StandardCharsets

/**
 * Protocolo local de la cámara (plataforma Hemeng/Huiyun, familia HDlivecam/Care).
 *
 * Portado fielmente desde la implementación de referencia en Python (hm_bridge.py),
 * validada en vivo contra la cámara (192.168.66.1) el 2026-12-04.
 *
 * Enteros big-endian salvo donde se indique.
 *
 * La app SÓLO construye TRES mensajes:
 *   1) descubrimiento (beacon UDP)
 *   2) autenticación (TestRequest)
 *   3) poner Wi-Fi (cat4/sub1)
 * NUNCA se emite ningún otro opcode (hay órdenes que formatean la SD o reinician la cámara).
 */
object CameraProtocol {

    const val CAM_IP = "192.168.66.1"
    const val DISC_PORT = 5564

    /**
     * Credencial inventada y fija. Sin Internet, la cámara NO valida la credencial de
     * propietario: en el handshake local acepta cualquier credencial no vacía. No hace
     * falta ningún código real del dueño ni ninguna cuenta.
     */
    const val TOKEN = "hdlivecam"
    const val SRCID = "hdlivecam"
    const val SRCID2 = "jud"

    /** Número de petición para «poner Wi-Fi» (cualquier valor sirve). */
    const val SET_WIFI_REQID = 74001L

    /** str UTF-8 -> exactamente n bytes, relleno con ceros (o truncado). */
    fun pad(s: String, n: Int): ByteArray {
        val src = s.toByteArray(StandardCharsets.UTF_8)
        val out = ByteArray(n)
        System.arraycopy(src, 0, out, 0, minOf(src.size, n))
        return out
    }

    private fun putBE16(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v ushr 8) and 0xFF).toByte()
        b[off + 1] = (v and 0xFF).toByte()
    }

    private fun putLE16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putBE32(b: ByteArray, off: Int, v: Long) {
        b[off] = ((v ushr 24) and 0xFF).toByte()
        b[off + 1] = ((v ushr 16) and 0xFF).toByte()
        b[off + 2] = ((v ushr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    fun getBE16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    /**
     * 1) Descubrimiento — paquete UDP de 256 bytes.
     * Se manda a 192.168.66.1:5564 ~1 vez por segundo durante toda la sesión.
     */
    fun buildDiscovery(appTcp: Int, appUdp: Int): ByteArray {
        val b = ByteArray(0x100)
        b[0x00] = 0x23; b[0x01] = 0x00; b[0x02] = 0x02; b[0x03] = 0x01
        putLE16(b, 0x08, 0x0102)      // little-endian -> 02 01
        putBE16(b, 0x0C, appTcp)      // puerto TCP «anunciado» (da igual, 0x2121)
        putBE16(b, 0x0E, appUdp)      // puerto UDP local en el que escuchamos
        return b
    }

    data class Announce(val did: String, val tcpPort: Int)

    /**
     * Respuesta de la cámara (announce). Válida si resp[0]==0x23 && resp[2]==0x02 &&
     * resp[3] in {0x10, 0x40}. Devuelve null si no lo es.
     *   tcp_port (puerto del slot) = BE16 en 0x0C
     *   did = cadena terminada en NUL, 16 bytes en 0x24
     */
    fun parseAnnounce(d: ByteArray, len: Int): Announce? {
        if (len < 0x40) return null
        if (d[0x00].toInt() and 0xFF != 0x23) return null
        if (d[0x02].toInt() and 0xFF != 0x02) return null
        val kind = d[0x03].toInt() and 0xFF
        if (kind != 0x10 && kind != 0x40) return null
        var end = 0x24
        while (end < 0x34 && d[end].toInt() != 0) end++
        val did = String(d, 0x24, end - 0x24, StandardCharsets.ISO_8859_1)
        val tcp = getBE16(d, 0x0C)
        return Announce(did, tcp)
    }

    /**
     * 2) Autenticación (TestRequest) — 184 bytes (0xB8).
     * El «group» se deja vacío (el DID identifica el dispositivo).
     */
    fun buildAuth(did: String): ByteArray {
        val b = ByteArray(0xB8)
        b[0x00] = 0x23; b[0x01] = 0x00; b[0x02] = 0x00; b[0x03] = 0x01
        putBE16(b, 0x04, 0xB8)        // longitud total 184
        b[0x08] = 0x02; b[0x09] = 0x01; b[0x0A] = 0x01
        System.arraycopy(pad(TOKEN, 16), 0, b, 0x34, 16)
        System.arraycopy(pad(SRCID, 16), 0, b, 0x48, 16)
        System.arraycopy(pad(SRCID2, 16), 0, b, 0x58, 16)
        System.arraycopy(pad(did, 16), 0, b, 0x6C, 16)
        return b
    }

    /**
     * 3) Poner Wi-Fi (cat4/sub1) — 222 bytes (0xDE).
     *   0x58 srcid (16)  0x68 srcid2 (16)  0x78 cuatro ceros  0x7C 0x02
     *   0x7E SSID (64, UTF-8)   0xBE contraseña (32, UTF-8, máx. 31 + NUL)
     *
     * @throws IllegalArgumentException si el SSID o la contraseña no caben.
     */
    fun buildSetWifi(reqId: Long, ssid: String, password: String): ByteArray {
        val ssidBytes = ssid.toByteArray(StandardCharsets.UTF_8)
        val passBytes = password.toByteArray(StandardCharsets.UTF_8)
        require(ssidBytes.size in 1..32) { "El SSID debe ocupar entre 1 y 32 bytes." }
        require(passBytes.size <= 31) { "La contraseña debe ocupar como mucho 31 bytes." }

        val b = ByteArray(0xDE)
        b[0x00] = 0x23; b[0x01] = 0x00; b[0x02] = 0x04; b[0x03] = 0x01
        putBE16(b, 0x04, 0xDE)        // longitud total 222
        putBE32(b, 0x08, reqId)
        System.arraycopy(pad(SRCID, 16), 0, b, 0x58, 16)
        System.arraycopy(pad(SRCID2, 16), 0, b, 0x68, 16)
        // 0x78..0x7C quedan a cero
        b[0x7C] = 0x02
        System.arraycopy(pad(ssid, 64), 0, b, 0x7E, 64)
        System.arraycopy(pad(password, 32), 0, b, 0xBE, 32)
        return b
    }
}
