package com.oleather.app.ui.reader
import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import com.oleather.app.ui.theme.ReaderMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
internal fun Modifier.readerDoubleTapAutoHide(autoHide: Boolean, blocked: Boolean, onToggle: () -> Unit): Modifier =
  this.pointerInput(autoHide, blocked) {
    if (!autoHide) return@pointerInput
    var lastTap = 0L
    awaitEachGesture {
      awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      val t = SystemClock.uptimeMillis()
      if (t - lastTap < 280L && !blocked) { onToggle(); lastTap = 0L } else lastTap = t
    }
  }
internal fun Modifier.readerDismissFanOnTouch(fanOpen: Boolean, onClose: () -> Unit): Modifier =
  this.pointerInput(fanOpen) {
    if (!fanOpen) return@pointerInput
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      val t0 = SystemClock.uptimeMillis()
      while (true) {
        val ev = awaitPointerEvent(PointerEventPass.Initial)
        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
        if (!ch.pressed) break
        if (SystemClock.uptimeMillis() - t0 > 50L || (ch.position - down.position).getDistance() > 12f) { onClose(); break }
      }
    }
  }
internal fun Modifier.readerEdgeBrightness(ctx: Context, onHud: (Int?) -> Unit): Modifier =
  this.pointerInput(Unit) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      var locked = false
      while (true) {
        val ev = awaitPointerEvent(PointerEventPass.Initial)
        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
        if (!ch.pressed) { onHud(null); break }
        val dy = ch.position.y - ch.previousPosition.y
        if (!locked && abs(ch.position.y - down.position.y) > 10f && abs(ch.position.y - down.position.y) > abs(ch.position.x - down.position.x) * 1.3f) locked = true
        if (locked) {
          ev.changes.forEach { it.consume() }
          (ctx as? Activity)?.window?.let { w ->
            val lp = w.attributes
            val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
            val nxt = (cur - dy / size.height.coerceAtLeast(1)).coerceIn(0.02f, 1f)
            lp.screenBrightness = nxt; w.attributes = lp; onHud((nxt * 100).toInt())
          }
        }
      }
    }
  }
internal fun Modifier.readerOutsideBmDismiss(onDismiss: () -> Unit): Modifier =
  this.pointerInput(Unit) {
    awaitEachGesture {
      val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
      val holdMs = (viewConfiguration.longPressTimeoutMillis * 0.75f).toLong()
      val twoInchesPx = 320.dp.toPx()
      val t0 = SystemClock.uptimeMillis()
      while (true) {
        val ev = awaitPointerEvent(PointerEventPass.Initial)
        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
        if (!ch.pressed) break
        if (abs(ch.position.y - down.position.y) > twoInchesPx) { onDismiss(); break }
        if ((ch.position - down.position).getDistance() <= 18f && SystemClock.uptimeMillis() - t0 >= holdMs) { ev.changes.forEach { it.consume() }; onDismiss(); break }
      }
    }
  }