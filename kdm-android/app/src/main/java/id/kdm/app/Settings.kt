// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class Settings(context: Context) {
    private val p = context.getSharedPreferences("xdm", Context.MODE_PRIVATE)

    /** Jumlah koneksi per unduhan baru (4, 8, 16). */
    var connections by mutableStateOf(p.getInt("conn", 8))
        private set
    var wifiOnly by mutableStateOf(p.getBoolean("wifi", false))
        private set
    /** Hue warna tema (0-360), atau -1 untuk warna dinamis dari wallpaper (Android 12+). */
    var hue by mutableStateOf(p.getInt("hue", 265))
        private set

    fun setConnections(v: Int) { connections = v; p.edit().putInt("conn", v).apply() }
    fun setWifiOnly(v: Boolean) { wifiOnly = v; p.edit().putBoolean("wifi", v).apply() }
    fun setHue(v: Int) { hue = v; p.edit().putInt("hue", v).apply() }
}
