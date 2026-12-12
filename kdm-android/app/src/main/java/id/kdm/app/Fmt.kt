// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import java.util.Locale

object Fmt {
    fun size(b: Long): String = when {
        b >= 1L shl 30 -> String.format(Locale.getDefault(), "%.1f GB", b / 1073741824.0)
        b >= 1L shl 20 -> String.format(Locale.getDefault(), "%d MB", b shr 20)
        b >= 1024 -> String.format(Locale.getDefault(), "%d KB", b shr 10)
        else -> "$b B"
    }

    fun speed(bytesPerSec: Float): String =
        if (bytesPerSec >= 1_000_000f) String.format(Locale.getDefault(), "%.1f MB/s", bytesPerSec / 1_000_000f)
        else String.format(Locale.getDefault(), "%d KB/s", (bytesPerSec / 1000f).toInt())

    /** "4,1" untuk kartu kecepatan. */
    fun mbps(bytesPerSec: Double): String = String.format(Locale.US, "%.1f", bytesPerSec / 1_000_000.0).replace('.', ',')
}
