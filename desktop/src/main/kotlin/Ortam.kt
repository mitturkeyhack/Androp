package com.erkamyazilim.androp

import java.io.FileInputStream
import java.io.InputStream

/** Ortak motor dosyalarının beklediği, Android'de başka dosyada duran küçük parçalar. */
const val BLOCK = 4 * MIB
internal fun InputStream.seekTo(at: Long) {
    if (this is FileInputStream) { channel.position(at); return }
    var left = at
    while (left > 0) { val n = skip(left); if (n > 0) left -= n else { if (read() < 0) throw java.io.EOFException(); left-- } }
}
