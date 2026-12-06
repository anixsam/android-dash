package dev.anix.dash.ble

import android.os.Handler

/**
 * Android's GATT client drops a request made while another is in flight, so
 * every read, write, MTU request and discovery goes through this queue, one at
 * a time. Call [completed] from the matching GATT callback.
 */
class GattQueue(private val handler: Handler, private val log: (String) -> Unit) {
    private class Op(val name: String, val start: () -> Boolean)

    private val ops = ArrayDeque<Op>()
    private var current: Op? = null

    private val timeout = Runnable {
        log("GATT step timed out: ${current?.name}")
        current = null
        next()
    }

    /** [start] returns false when Android refused to start the operation. */
    fun enqueue(name: String, start: () -> Boolean) = handler.post {
        ops.addLast(Op(name, start))
        if (current == null) next()
    }

    fun completed() = handler.post {
        handler.removeCallbacks(timeout)
        current = null
        next()
    }

    fun clear() = handler.post {
        handler.removeCallbacks(timeout)
        ops.clear()
        current = null
    }

    private fun next() {
        val op = ops.removeFirstOrNull() ?: return
        current = op
        val started = runCatching { op.start() }.getOrElse { log("GATT step crashed: ${op.name}: $it"); false }
        if (started) {
            handler.postDelayed(timeout, TIMEOUT_MS)
        } else {
            log("GATT step refused: ${op.name}")
            current = null
            handler.post { next() }
        }
    }

    private companion object { const val TIMEOUT_MS = 5_000L }
}
