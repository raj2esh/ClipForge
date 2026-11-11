package app.clipforge.core.common

import java.util.UUID

fun newId(prefix: String = ""): String = prefix + UUID.randomUUID().toString().take(12)

fun formatTime(us: Long, frames: Boolean = false): String {
    val total = (us.coerceAtLeast(0) / 1000)
    val ms = total % 1000
    val s = (total / 1000) % 60
    val m = (total / 60000) % 60
    val h = total / 3_600_000
    val base = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    return if (frames) "$base.%02d".format(ms / 10) else "$base.%d".format(ms / 100)
}
