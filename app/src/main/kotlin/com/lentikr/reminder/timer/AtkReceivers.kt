package com.lentikr.reminder.timer

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.nnci.addintimer.Lunar
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The alarm sound belongs to the 任务执行界面 itself, not to the notification channel: some
 * ROMs silently downgrade notification importance, and then the timer would fire with no sound.
 * A single shared player lets the notification actions (终止 / 贪睡) stop it from the receiver.
 *
 * 2.6.0 switched from [Ringtone] to [MediaPlayer] because the ALARM parameters require control
 * the Ringtone API does not offer:
 *   act[9]  音量大小  → maximum volume (不改变 / 10%..100%)
 *   act[10] 渐响模式  → ramp from ~10% of that volume to the maximum over 10..90 seconds
 *   act[12] 振动类型  → 无振动 / 跟随音乐起停 / 音乐前振动10–30秒
 * Ringtone can only start at full volume, which is exactly the "渐强被忽略，一上来就是最高音量"
 * complaint. MediaPlayer also takes a partial wake lock of its own (setWakeMode), so the tone
 * keeps playing with the screen off instead of being frozen a second after it starts.
 */
object AtkAlarmSound {
  private var player: MediaPlayer? = null
  private var ringtone: Ringtone? = null
  private var vibrator: Vibrator? = null
  // 3.6.9：振动是否已在本次响铃中发起。后台发起的振动可能被 OEM 静默丢弃，前台服务进入
  // 前台后会强制补发一次（见 AtkAlarmService）。
  private var vibrationRunning = false
  private var handler: Handler? = null
  private var rampTask: Runnable? = null
  private var currentId = -1L
  private var active = false
  // Smart Alarm acquires a PARTIAL_WAKE_LOCK at the very top of AlarmReceiver.onReceive().
  // This singleton keeps it alive after the receiver returns, until the alarm is dismissed.
  private var cpuLock: PowerManager.WakeLock? = null
  // An active media session legitimates the mediaPlayback foreground service: without it,
  // Android 14+ kills the service ~1s after startForeground because the mediaPlayback type
  // is "misused" (no session). That kill took the ringtone down with it, which is exactly the
  // "锁屏 / 退到后台就听不到闹钟" symptom.
  private var mediaSession: MediaSession? = null
  // 3.6.5：渐强改为渐变「闹钟」系统流音量（跨 ROM 可闻）。保存原音量以便停止时恢复。
  private var audioManager: AudioManager? = null
  private var originalAlarmVolume = -1
  private var maxAlarmVolume = 1
  private var streamRampActive = false
  private var streamRampTask: Runnable? = null
  private var streamHandler: Handler? = null

  fun isPlaying(): Boolean = active

  /** Hold the CPU awake from the alarm broadcast until the user dismisses the alarm. */
  fun holdCpu(context: Context) {
    try {
      if (cpuLock?.isHeld == true) return
      val pm = context.applicationContext
        .getSystemService(Context.POWER_SERVICE) as PowerManager
      cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AddinTimer:fire").apply {
        setReferenceCounted(false)
        acquire(20 * 60 * 1000L)
      }
      AtkDiag.log(context, "触发: 已获取 CPU 唤醒锁")
    } catch (e: Exception) {
      AtkDiag.log(context, "触发: CPU 唤醒锁失败 ${e.message}")
    }
  }

  private fun releaseCpu() {
    try {
      if (cpuLock?.isHeld == true) cpuLock?.release()
    } catch (e: Exception) {
    }
    cpuLock = null
  }

  /**
   * Play the tone configured on [item] (act[6] 铃声类型 + act[7] 选择路径). Passing null keeps
   * the old behaviour of the system default alarm tone.
   *
   * The call is idempotent for the same task: the receiver starts the tone first (so a locked
   * screen rings the instant the alarm fires), then the foreground service and later the
   * 执行界面 call play() again for the same task and must not restart it from the beginning.
   */
  fun play(context: Context, item: AtkItem? = null, force: Boolean = false, delayMs: Long = 0, vibrateOverride: Int = -1) {
    val app = context.applicationContext
    val itemId = item?.id ?: -1L
    if (!force && active && currentId == itemId) {
      AtkDiag.log(app, "音: 任务 $itemId 正在播放，跳过重复调用")
      // 3.6.9：铃声虽已在响，振动却可能没起来——第一次 play() 发生在广播接收器里，此时前台服务
      // 尚未 startForeground，部分 ROM（ColorOS/一加）会静默丢弃后台应用发起的振动。后续 服务 /
      // 执行界面 再次调用 play() 时，在这里于前台上下文补发一次振动。
      ensureVibration(app, item, vibrateOverride)
      return
    }
    stop()
    currentId = itemId

    val uri = try {
      if (item != null) AtkRingtone.resolve(app, item) else AtkRingtone.defaultAlarm(app)
    } catch (e: Exception) {
      null
    }

    // 音量大小 (act[9]): 0 = 不改变 → full; n = n*10%.
    val volMode = item?.let { AtkItem.intOf(it.actValue(9)) } ?: 0
    val maxVol = if (volMode <= 0) 1f else (volMode * 10).coerceIn(10, 100) / 100f
    // 渐响模式 (act[10]): 0 = 立即; n = 渐响 n*10 秒.
    val rampMode = item?.let { AtkItem.intOf(it.actValue(10)) } ?: 0
    val rampSeconds = (rampMode * 10).coerceIn(0, 90)

    // 3.6.5：渐强改用 AudioManager 渐变系统「闹钟」流音量——这是跨 ROM 真正可闻的渐强方式。
    // 部分机型 MediaPlayer / Ringtone 的 setVolume 被忽略，导致此前「一上来最大声」或「一直比较小、
    // 根本不渐强」。播放器/铃声仅按用户设定的相对音量(maxVol)出声，音量大小由闹钟流音量 envelope
    // 控制：从约 15% 渐变到用户当前的闹钟音量；停止时恢复原音量。
    val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    audioManager = am
    originalAlarmVolume = try { am?.getStreamVolume(AudioManager.STREAM_ALARM) ?: -1 } catch (e: Exception) { -1 }
    maxAlarmVolume = try { am?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 1 } catch (e: Exception) { 1 }
    val targetStream = if (originalAlarmVolume > 0) originalAlarmVolume else maxAlarmVolume
    val startStream = (targetStream * 0.15f).toInt().coerceAtLeast(1)
    // 先清掉上一次可能仍在跑的渐强（此前 handler 字段为空导致无法取消，会出现两次渐强叠加、
    // 音量跳动或提前到顶），再开始本次渐强。
    streamRampTask?.let { streamHandler?.removeCallbacks(it) }
    streamRampActive = rampSeconds > 0 && am != null
    if (streamRampActive) rampStream(startStream, targetStream, rampSeconds)

    // 3.6.5：实际起播逻辑封装为 lambda，便于在「执行等待倒计时」下延迟执行。
    val beginTone: () -> Unit = {
      if (uri == null) {
        AtkDiag.log(app, "音: act[7]=「无」，只振动")
      } else if (startPlayer(app, uri, maxVol)) {
        AtkDiag.log(app, "音: MediaPlayer 起播 相对音量=${(maxVol * 100).toInt()}% 渐响(闹钟流)=$rampSeconds s")
      } else if (startRingtone(app, uri, maxVol)) {
        AtkDiag.log(app, "音: MediaPlayer 失败，回退 Ringtone 相对音量=${(maxVol * 100).toInt()}%")
      } else {
        AtkDiag.log(app, "音: 无法播放 $uri")
      }
      // 振动（act[12] 或全局「伴随振动模式」覆盖）。
      startVibration(app, item, if (vibrateOverride >= 0) vibrateOverride else null)
      // Activate the media session AFTER the player is up so the mediaPlayback foreground service
      // is genuinely playing media when startForeground claims that type.
      activateSession(app)
      // Safety net: never let a tone ring forever. Force-stop after 10 minutes from tone start.
      try {
        Handler(Looper.getMainLooper()).postDelayed({
          if (active && currentId == itemId) {
            AtkDiag.log(app, "音: 到达 10 分钟上限，自动停止")
            stop()
          }
        }, 10 * 60 * 1000L)
      } catch (e: Exception) {
      }
    }

    // 3.1.0: take the CPU wake lock so the tone keeps ringing (and, for 执行等待倒计时, the
    // countdown stays accurate) with the screen off.
    holdCpu(app)
    if (delayMs > 0) {
      AtkDiag.log(app, "音: 执行等待倒计时 ${delayMs}ms 后起播")
      Handler(Looper.getMainLooper()).postDelayed(beginTone, delayMs)
    } else {
      beginTone()
    }
  }

  /**
   * Create and activate a media session while the alarm rings. Android 14+ only keeps a
   * `mediaPlayback` foreground service alive (and out of the "abusing FGS type" bucket) when an
   * active session exists; without it the system tears the service down within ~1 second, which
   * silenced the ringtone the moment the user left the app. The session is released in [stop()].
   */
  private fun activateSession(context: Context) {
    try {
      val ms = MediaSession(context.applicationContext, "AddinTimer:alarm")
      ms.setCallback(object : MediaSession.Callback() {})
      ms.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
      val state = PlaybackState.Builder()
        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
        .setActions(PlaybackState.ACTION_PLAY)
        .build()
      ms.setPlaybackState(state)
      ms.isActive = true
      mediaSession?.release()
      mediaSession = ms
    } catch (e: Exception) {
      AtkDiag.log(context, "音: MediaSession 创建失败 ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  /** Exposed so the alarm notification can be linked to the session (Android 21+). */
  fun sessionToken(): MediaSession.Token? = try { mediaSession?.sessionToken } catch (e: Exception) { null }

  private fun startPlayer(context: Context, uri: android.net.Uri, volume: Float): Boolean = try {
    val p = MediaPlayer()
    p.setAudioAttributes(
      AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build(),
    )
    // Keeps the CPU alive for the whole ring even with the screen off.
    p.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
    p.setDataSource(context, uri)
    p.isLooping = true
    p.setOnErrorListener { _, _, _ -> true }
    p.setVolume(volume, volume)
    p.prepare()
    p.start()
    player = p
    active = true
    true
  } catch (e: Exception) {
    AtkDiag.log(context, "音: MediaPlayer 异常 ${e.javaClass.simpleName}: ${e.message}")
    try { player?.release() } catch (ignored: Exception) { }
    player = null
    active = false
    false
  }

  private fun startRingtone(context: Context, uri: android.net.Uri, volume: Float): Boolean = try {
    val r = RingtoneManager.getRingtone(context, uri)
    if (r == null) {
      false
    } else {
      try { r.isLooping = true } catch (e: Exception) { }
      r.audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      r.play()
      // 3.6.5：Ringtone 路径同样支持渐响（API 28+）。此前回退到 Ringtone 时一上来就是最大音量，
      // 正是「渐强被忽略」的根因——部分机型 MediaPlayer 播放自定义铃声 URI 会失败从而走此路径。
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        try { r.setVolume(volume) } catch (e: Exception) { }
      }
      ringtone = r
      active = true
      true
    }
  } catch (e: Exception) {
    false
  }

  /**
   * 3.6.5：渐强核心——逐秒抬升系统「闹钟」流音量，从 startIdx 渐变到 targetIdx，恰好用时 seconds 秒。
   * 这是跨 ROM 真正可闻的渐强（MediaPlayer/Ringtone.setVolume 在不少机型被忽略）。
   * 播放器/铃声本身保持用户在「音量大小」里设定的相对音量，音量起伏完全由该 envelope 控制。
   * 采用 smoothstep 缓入曲线：前段更轻、末段才到顶，避免「一上来就很大声 / 很快到最大音量」的观感，
   * 同时保证在设置的时长内（如 10 秒）才真正到达目标音量。
   */
  private fun rampStream(startIdx: Int, targetIdx: Int, seconds: Int) {
    val am = audioManager ?: return
    val h = Handler(Looper.getMainLooper())
    streamHandler = h
    var step = 0
    val task = object : Runnable {
      override fun run() {
        step++
        // smoothstep：f(0)=0, f(1)=1，起步平缓、末段加速，全程正好 seconds 秒。
        val t = (step.toFloat() / seconds).coerceIn(0f, 1f)
        val f = t * t * (3f - 2f * t)
        val v = (startIdx + (targetIdx - startIdx) * f).toInt().coerceIn(0, maxAlarmVolume)
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } catch (e: Exception) { }
        if (step < seconds) h.postDelayed(this, 1000L) else streamRampActive = false
      }
    }
    streamRampTask = task
    try { am.setStreamVolume(AudioManager.STREAM_ALARM, startIdx, 0) } catch (e: Exception) { }
    h.postDelayed(task, 1000L)
  }

  /** 停止时把「闹钟」流音量恢复到用户原本的设置，避免污染其它闹钟。 */
  private fun restoreStreamVolume() {
    if (originalAlarmVolume > 0) {
      try { audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, originalAlarmVolume, 0) } catch (e: Exception) { }
    }
    originalAlarmVolume = -1
    streamRampActive = false
  }

  /**
   * 3.6.9：确保「本次响铃」确实带振动。第一次 play() 来自后台广播，部分 ROM 会静默丢弃后台
   * 振动；前台服务进入前台后以 force=true 再发一次，即可覆盖所有屏幕模式（含「不点亮屏幕」）。
   * force=false 时只在尚未发起时补，避免反复 cancel 造成振动断续、或覆盖全局振动模式。
   */
  fun ensureVibration(context: Context, item: AtkItem?, vibrateOverride: Int = -1, force: Boolean = false) {
    if (!active) return
    val desired = if (vibrateOverride >= 0) vibrateOverride
      else (item?.let { AtkItem.intOf(it.actValue(12)) } ?: 1)
    if (desired <= 0) return
    // 只要已经发起过就不再重启：后续 服务 / 执行界面 的 play() 不带 override，若在这里比较
    // 模式会把广播里按全局「伴随振动模式」启动的振动误判成需要覆盖。强制补发（force）例外。
    if (!force && vibrationRunning) return
    try { vibrator?.cancel() } catch (e: Exception) { }
    vibrationRunning = false
    startVibration(context.applicationContext, item, if (vibrateOverride >= 0) vibrateOverride else null)
  }

  /** 振动类型 (act[12]): 0 无振动 / 1 跟随音乐起停 / 2..4 音乐前振动 10..30 秒.
   *  override >=0 时为全局「伴随振动模式」覆盖（短振动=1 / 长振动=4）。 */
  private fun startVibration(context: Context, item: AtkItem?, override: Int? = null) {
    val mode = override ?: (item?.let { AtkItem.intOf(it.actValue(12)) } ?: 1)
    if (mode <= 0) {
      AtkDiag.log(context, "音: 振动未启用 mode=$mode")
      return
    }
    val vib: Vibrator = try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
      } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
      }
    } catch (e: Exception) {
      AtkDiag.log(context, "音: 取振动器失败 ${e.javaClass.simpleName}: ${e.message}")
      return
    }
    try {
      if (!vib.hasVibrator()) {
        AtkDiag.log(context, "音: 设备无振动器")
        return
      }
      if (mode == 1) {
        // 标准成对波形：delay=0 / on=700ms / off=500ms，从索引 1 循环。此前用奇数长度 5 项 +
        // repeat=0，部分 OEM 会静默忽略，正是「只有铃声没有振动」的诱因之一。
        vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 500), 1))
      } else {
        // 10 s per step: five 2-second cycles (450 ms on / 550 ms off).
        val cycles = mode * 5
        val pattern = LongArray(cycles * 2 + 1)
        pattern[0] = 0L
        for (i in 0 until cycles * 2) pattern[i + 1] = if (i % 2 == 0) 450L else 550L
        vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
      }
      vibrator = vib
      vibrationRunning = true
      AtkDiag.log(context, "音: 振动已启动 mode=$mode")
    } catch (e: Exception) {
      AtkDiag.log(context, "音: 振动启动失败 ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  fun stop() {
    try {
      rampTask?.let { handler?.removeCallbacks(it) }
    } catch (e: Exception) {
    }
    rampTask = null
    handler = null
    try { streamRampTask?.let { streamHandler?.removeCallbacks(it) } } catch (e: Exception) { }
    streamRampTask = null
    streamHandler = null
    restoreStreamVolume()
    try {
      mediaSession?.release()
    } catch (e: Exception) {
    }
    mediaSession = null
    try {
      player?.let { if (it.isPlaying) it.stop() }
    } catch (e: Exception) {
    }
    try { player?.release() } catch (e: Exception) { }
    player = null
    try { ringtone?.stop() } catch (e: Exception) { }
    ringtone = null
    try { vibrator?.cancel() } catch (e: Exception) { }
    vibrator = null
    vibrationRunning = false
    releaseCpu()
    active = false
    currentId = -1L
  }
}

class AtkReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    val store = AtkStore(context)
    val engine = AtkEngine(context)
    val id = intent.getLongExtra(AtkEngine.EXTRA_ID, -1L)

    when (action) {
      AtkEngine.ACTION_BOOT, Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
      Intent.ACTION_MY_PACKAGE_REPLACED -> {
        engine.ensureChannel()
        engine.rescheduleAll()
      }

      AtkEngine.ACTION_FIRE -> {
        // 3.7.1：新的一次响铃开始，清掉上一次的静音 / 用户解锁接管状态。
        AtkAlarmState.reset()
        val pending = goAsync()
        val force = intent.getBooleanExtra(AtkEngine.EXTRA_FORCE, false)
        val item = if (id >= 0) store.get(id) else null
        AtkDiag.log(
          context,
          "触发 id=$id 启用=${item?.enabled} force=$force",
        )
        if (item != null && (item.enabled || force)) {
          // 3.1.0 ROOT-CAUSE FIX. 3.0.0 posted the full-screen notification from THIS
          // background broadcast, on an id reused by 测试执行, with setOnlyAlertOnce(true).
          // Android 12+ only honours setFullScreenIntent for a genuinely NEW alerting
          // notification coming from an app in the foreground; a background re-post is treated
          // as a silent refresh, so SystemUI never launched the 执行界面. The log proved it:
          // "触发 / 全屏通知: 已从广播发出 / 执行界面: 已请求直接启动" all appeared, yet the
          // screen stayed dark until the user unlocked and tapped the notification.
          //
          // SunriseAlarm (verified working on this device) mounts the full-screen notification
          // as the FOREGROUND SERVICE's startForeground() notification; Smart Alarm posts it
          // from inside its LaunchAlarm service. So the notification now belongs to the
          // service, never to this broadcast.
          engine.ensureChannel()
          // 3.6.5：通话中例外（全局 call）。
          val callMode = engine.globalCallMode()
          if (callMode != "无例外" && engine.isInCall()) {
            if (callMode == "停止执行") {
              AtkDiag.log(context, "触发: 通话中，按设置停止执行 id=$id")
              // 3.7.9：触发链路禁止自动停用，避免本次响铃被随后读取的服务/界面判为已停用。
              engine.schedule(item, expiredAllowed = false)
              engine.refreshNext()
              pending.finish()
              return
            } else if (callMode == "延迟5分钟执行") {
              AtkDiag.log(context, "触发: 通话中，按设置延迟5分钟 id=$id")
              engine.fireNowDelayed(id, 5 * 60 * 1000L)
              pending.finish()
              return
            }
          }
          // 1) Tone first: a killed/slow service must not leave the alarm silent.
          //    play() also acquires the CPU wake lock for the whole ringing period.
          AtkAlarmSound.play(
            context, item,
            delayMs = engine.globalWaitMs(),
            vibrateOverride = engine.globalVibrate(),
          )
          // 2) Start the FGS; IT mounts the full-screen notification via startForeground()
          //    AND directly starts the 执行界面 (3.6.0: see AtkAlarmService). A foreground
          //    process launch is the only path ColorOS honours for turning the screen on.
          startAlarmService(context, engine, id, force, fromSnooze = false)
          AtkDiag.log(context, "全屏通知: 已交给前台服务挂载并直接拉起执行界面 id=$id")
          store.log(id, 1, item.name)
          // 3.7.9 严重缺陷修复：到点触发时一次性任务的 nextMillis 已归零（本次触发的原因），
          // 这里绝不能把任务落库停用——紧随其后的前台服务 / 执行界面读到 enabled=false 会
          // 立刻 stopEverything()/finish()，正是「到点不响、解锁后 APP 直接退出」的根因。
          engine.schedule(item, expiredAllowed = false)
          engine.refreshNext()
        }
        // 3.6.0：移除 2.5s 看门狗。直接拉起改由前台服务（处于前台的进程）同步完成，不再依赖被
        // ColorOS 吞掉的 FSI、也不再由本广播延迟兜底。goAsync 的 CPU 窗口在启动前台服务后立即结束；
        // 铃声/CPU 唤醒锁由 AtkAlarmSound 持有，前台服务继续保活。
        pending.finish()
      }

      "app.lentikr.reminder.ATK_SNOOZE_FIRE" -> {
        AtkAlarmState.reset()
        val item = if (id >= 0) store.get(id) else null
        AtkDiag.log(context, "贪睡到点 id=$id 任务=${item?.name}")
        if (item != null && item.enabled) {
          engine.ensureChannel()
          // 3.6.5：通话中例外（全局 call）同样作用于贪睡重响。
          val callMode = engine.globalCallMode()
          if (callMode != "无例外" && engine.isInCall()) {
            if (callMode == "停止执行") {
              AtkDiag.log(context, "贪睡到点: 通话中，停止执行 id=$id")
              return
            } else if (callMode == "延迟5分钟执行") {
              AtkDiag.log(context, "贪睡到点: 通话中，延迟5分钟 id=$id")
              engine.fireNowDelayed(id, 5 * 60 * 1000L)
              return
            }
          }
          AtkAlarmSound.play(
            context, item,
            delayMs = engine.globalWaitMs(),
            vibrateOverride = engine.globalVibrate(),
          )
          startAlarmService(context, engine, id, false, fromSnooze = true)
          AtkDiag.log(context, "全屏通知: 已交给前台服务挂载（贪睡）id=$id")
          store.log(id, 2, item.name + " 贪睡")
        }
      }

      // 3.6.9：电源键「暂停提醒」到期——按设置暂停 N 分钟后重新执行本次任务（声音 + 振动 +
      // 通知 / 执行界面），而不是把任务停掉。与贪睡重响共用同一条触发链。
      "app.lentikr.reminder.ATK_PAUSE_RESUME" -> {
        AtkAlarmState.reset()
        val item = if (id >= 0) store.get(id) else null
        AtkDiag.log(context, "暂停结束，继续执行 id=$id 任务=${item?.name}")
        if (item != null && item.enabled) {
          engine.ensureChannel()
          AtkAlarmSound.play(
            context, item,
            delayMs = engine.globalWaitMs(),
            vibrateOverride = engine.globalVibrate(),
          )
          startAlarmService(context, engine, id, false, fromSnooze = true)
          AtkDiag.log(context, "全屏通知: 暂停结束后已重新挂载 id=$id")
          store.log(id, 3, item.name + " 暂停后继续")
        }
      }

      // 3.7.3：静音时长到点 —— 像贪睡一样重新执行本次任务（声音 + 振动 + 通知 / 执行界面）。
      // 静音期间服务还活着，所以 freshMount=true 让服务按「全新一次响铃」重置状态、解除静音形态。
      "app.lentikr.reminder.ATK_MUTE_RESUME" -> {
        // 状态重置交给前台服务的 freshMount 分支：它要先读到 faceVisible，才能把用户已打开的
        // 静音界面刷回完整形态。这里不提前 reset。
        val item = if (id >= 0) store.get(id) else null
        AtkDiag.log(context, "静音结束，重新执行 id=$id 任务=${item?.name}")
        if (item != null && item.enabled) {
          engine.ensureChannel()
          AtkAlarmSound.play(
            context, item,
            delayMs = engine.globalWaitMs(),
            vibrateOverride = engine.globalVibrate(),
          )
          startAlarmService(context, engine, id, false, fromSnooze = true, freshMount = true)
          AtkDiag.log(context, "全屏通知: 静音结束后已重新挂载 id=$id")
          store.log(id, 1, item.name + " 静音后继续")
        }
      }

      AtkEngine.ACTION_SNOOZE -> {
        // 3.7.1：手动贪睡 = 选择贪睡时间时，执行界面会带上选中的分钟数；0 / 缺省用「预设时间」。
        val customMin = intent.getIntExtra(AtkEngine.EXTRA_SNOOZE_MINUTES, 0)
        AtkDiag.log(context, "贪睡 id=$id 自定义分钟=$customMin")
        AtkAlarmSound.stop()
        stopAlarmService(context)
        engine.dismiss(id)
        // item 在本分支作用域内需自行取出，用于读取「预设时间」作为重响间隔。
        val item = if (id >= 0) store.get(id) else null
        val minutes = if (customMin > 0) customMin.coerceIn(1, 60)
          else if (item != null) engine.snoozeMinutes(item) else 10
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
          context, (id * 7 + 6).toInt(),
          Intent(context, AtkReceiver::class.java).apply {
            this.action = "app.lentikr.reminder.ATK_SNOOZE_FIRE"
            putExtra(AtkEngine.EXTRA_ID, id)
          },
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = System.currentTimeMillis() + minutes * 60 * 1000L
        // 3.6.5：贪睡重响改回 setAlarmClock（与真实排程一致），保证深睡 / Doze 下也能准时唤醒，
        // 避免此前 setExactAndAllowWhileIdle 被延后投递导致「贪睡后再也不响」。
        val aci = AlarmManager.AlarmClockInfo(at, pi)
        try {
          alarms.setAlarmClock(aci, pi)
        } catch (e: SecurityException) {
          try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
          } catch (e2: SecurityException) {
            alarms.set(AlarmManager.RTC_WAKEUP, at, pi)
          }
        }
      }

      AtkEngine.ACTION_STOP -> {
        AtkDiag.log(context, "终止 id=$id")
        AtkAlarmSound.stop()
        stopAlarmService(context)
        engine.dismiss(id)
      }
    }
  }

  /**
   * A real firing runs through [AtkAlarmService]: this is where the full-screen notification is
   * mounted (startForeground), because Android 12+ ignores a full-screen intent posted by a
   * background app. If the FGS start itself is refused, the broadcast falls back to a direct
   * notify() + startActivity as a last resort.
   */
  private fun startAlarmService(
    context: Context,
    engine: AtkEngine,
    id: Long,
    force: Boolean,
    fromSnooze: Boolean = false,
    freshMount: Boolean = false,
  ) {
    val svc = Intent(context, AtkAlarmService::class.java).apply {
      putExtra(AtkAlarmService.EXTRA_ACTION, AtkAlarmService.ACTION_START)
      putExtra(AtkEngine.EXTRA_ID, id)
      putExtra(AtkAlarmService.EXTRA_FORCE, force)
      putExtra(AtkAlarmService.EXTRA_FROM_SNOOZE, fromSnooze)
      // 3.7.3：静音重响时服务实例仍在，需要强制按新一次响铃重新挂载。
      putExtra(AtkAlarmService.EXTRA_FRESH_MOUNT, freshMount)
    }
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(svc)
      } else {
        context.startService(svc)
      }
      AtkDiag.log(context, "前台服务: 启动请求已发出")
    } catch (e: Exception) {
      // Android 12+ / ColorOS may refuse a background FGS start. Without a service we have no
      // foreground context, so post the notification directly as the only remaining net.
      AtkDiag.log(context, "前台服务: 启动被拒 ${e.javaClass.simpleName}: ${e.message}")
      val item = runCatching { AtkStore(context).get(id) }.getOrNull() ?: return
      AtkAlarmSound.play(context, item)
      engine.showNotification(item, fullScreen = true, force = force)
      engine.launchAlarmFace(id, force, dedupe = true)
    }
  }

  private fun stopAlarmService(context: Context) {
    try {
      context.stopService(Intent(context, AtkAlarmService::class.java))
    } catch (e: Exception) {
    }
  }
}

/**
 * Full-screen alarm surface. 3.6.0 起它的主拉起路径是**前台服务直接 startActivity**（对齐 Smart
 * Alarm-v2.7.7，本机验证可用）：前台进程发起的启动不会被 ColorOS 当成后台启动，配合本 Activity 的
 * setShowWhenLocked + setTurnScreenOn + 屏幕唤醒锁即可可靠点亮屏幕并盖在锁屏之上。setFullScreenIntent
 * 通知仅作兜底（本机实测被吞，故不再依赖）。`setAlarmClock()` 与「广播里直接 startActivity」两种做法
 * OnePlus/ColorOS 都会拦截，已弃用。测试执行仍从 APP 前台直接打开本界面。
 *
 * It plays the tone itself (idempotent) and starts the foreground service for the persistent
 * notification + re-arm; dismissing this surface therefore does not silence an alarm the service
 * is still honouring (matches the system clock's behaviour when you swipe its surface away).
 */
class AtkAlarmActivity : ComponentActivity() {

  companion object {
    @Volatile
    private var launchedId = -1L
    @Volatile
    private var launchedAt = 0L
    /** Records that this alarm's 执行界面 was launched, used to dedupe re-launches from the
     *  foreground service (3.6.0: the service launches directly; the activity's own onCreate may
     *  re-enter the service, so we skip a second launch within the gap window). */
    fun markLaunched(id: Long) {
      launchedId = id
      launchedAt = System.currentTimeMillis()
    }
  }

  /** Held as state so a second alarm (onNewIntent) refreshes the visible task in place. */
  private val faceId = androidx.compose.runtime.mutableStateOf(-1L)
  private val faceForce = androidx.compose.runtime.mutableStateOf(false)
  /** 3.7.1：静音形态（只剩贪睡 / 终止，不播铃）。由服务在翻转静音 / 解锁静音任务时传入。 */
  private val faceMuted = androidx.compose.runtime.mutableStateOf(false)
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    faceId.value = intent.getLongExtra(AtkEngine.EXTRA_ID, -1L)
    faceForce.value = intent.getBooleanExtra(AtkEngine.EXTRA_FORCE, false)
    faceMuted.value = intent.getBooleanExtra(AtkEngine.EXTRA_MUTED, false)
    markLaunched(faceId.value)
    AtkDiag.log(
      this,
      "执行界面: 打开 id=${faceId.value} force=${faceForce.value} 静音=${faceMuted.value}",
    )

    val item = loadItem(faceId.value)
    if (item == null) {
      AtkDiag.log(this, "执行界面: 任务获取失败 id=${faceId.value}")
      finish()
      return
    }
    if (!item.enabled && !faceForce.value) {
      AtkDiag.log(this, "执行界面: 任务已停用，不响 id=${faceId.value}（base[10]=${item.base.getOrNull(10) ?: "?"}）")
      finish()
      return
    }

    // 3.6.4：屏幕模式（act[15] LOCK_TYPE）。0=不点亮屏幕：不去点亮屏幕，仅响铃 + 静默通知；
    // 1/2=点亮屏幕（但不解锁 / 并解锁）。不点亮屏幕时仍允许显示在锁屏之上（showWhenLocked），
    // 这样用户亮屏后可直接看到执行界面，只是不会主动把屏幕点亮。
    var lightScreen = AtkItem.intOf(item.actValue(15)) != 0
    // 3.6.5：全局「任务执行时电源模式」= 全唤醒 时，强制点亮屏幕（覆盖 per-timer act[15]）。
    if (AtkEngine(this).globalPowerForceLight()) lightScreen = true
    if (lightScreen) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
      } else {
        @Suppress("DEPRECATION")
        window.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
        )
      }
    } else {
      // 不点亮屏幕：仅声明可显示在锁屏之上（亮屏后可见），不调用 turnScreenOn，也不取屏幕唤醒锁。
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(true)
      } else {
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
      }
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    // Android 15+ forces edge-to-edge. Ask for insets explicitly so Compose's
    // statusBarsPadding()/navigationBarsPadding() work on every ROM and API level.
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
    // Theme.Reminder.Alarm already sets black system bars with light icons.

    // 3.2.0 诊断：确认「执行界面」到底有没有被系统真正拉起来、当时是否锁屏。如果这条日志出现
    // 但屏幕仍是黑的，说明是渲染 / 主题问题；如果连这条都没有，说明 FSI / 后台 startActivity 被
    // 系统或 OEM 拦下，需要走 SYSTEM_ALERT_WINDOW 悬浮窗兜底（下个版本）。
    // 3.3.0：新增「亮屏」诊断。锁屏=false 且亮屏=false = 设备睡着了但没锁屏，本应被亮屏唤醒锁
    // 点亮；若 3.3.0 后 onResume 的 亮屏 仍为 false，才是 OEM 连唤醒锁都吞了，届时再上悬浮窗兜底。
    acquireWakeLock(lightScreen)
    try {
      val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
      val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
      val interactive =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) pm.isInteractive
        else @Suppress("DEPRECATION") pm.isScreenOn
      AtkDiag.log(this, "执行界面: Activity 创建 锁屏=${km.isKeyguardLocked} 置顶=${isTaskRoot} 亮屏=$interactive 点亮屏幕=$lightScreen")
    } catch (e: Exception) {
    }

    // Play the tone immediately, straight from this (foreground, lock-screen) activity. The tone
    // is a process-wide singleton, so it keeps ringing even if this surface is dismissed while the
    // foreground service — and its notification — are still up.
    // 3.7.1：静音形态打开（翻转静音 / 解锁已静音的任务）时绝不重新播铃。
    if (!faceMuted.value) {
      AtkAlarmSound.play(this, item)
    } else {
      AtkDiag.log(this, "执行界面: 静音形态，跳过播铃 id=${faceId.value}")
    }
    // Start the foreground service for the persistent notification + re-arm. Because it is started
    // FROM a visible activity, the ROM treats it as foreground-started and does not tear it down
    // the way a cold background FGS start gets killed (the original cause of "锁屏听不到闹钟").
    startAlarmService(item.id, faceForce.value)
    val engine = AtkEngine(this)
    runCatching { AtkStore(this).log(item.id, 1, item.name) }
    // 3.7.9：执行界面回弹服务时的重排程禁止自动停用，避免本次响铃被中断。
    runCatching { engine.schedule(item, expiredAllowed = false) }
    runCatching { engine.refreshNext() }

    // Back also terminates the current alarm, exactly like the 终止 button.
    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        AtkAlarmSound.stop()
        stopService(Intent(this@AtkAlarmActivity, AtkAlarmService::class.java))
        AtkEngine(this@AtkAlarmActivity).dismiss(faceId.value)
        AtkAlarmState.reset()
        finish()
      }
    })
    setContent {
      val id by faceId
      val muted by faceMuted
      val fitem = remember(id) { loadItem(id) }
      AtkTheme {
        AlarmFace(
          item = fitem,
          muted = muted,
          // 3.7.1：静音只停声音 / 振动，任务与执行界面都保留（不再 dismiss）。通知前台服务
          // 切成静音态；界面随即只显示「贪睡 / 终止」，与原版一致。用户解锁后仍能看到这个界面。
          onMute = {
            faceMuted.value = true
            AtkAlarmSound.stop()
            try {
              startService(Intent(this@AtkAlarmActivity, AtkAlarmService::class.java).apply {
                putExtra(AtkAlarmService.EXTRA_ACTION, AtkAlarmService.ACTION_MUTE)
                putExtra(AtkEngine.EXTRA_ID, id)
              })
            } catch (e: Exception) {
              AtkDiag.log(this@AtkAlarmActivity, "执行界面: 静音通知服务失败 ${e.message}")
            }
          },
          // minutes = 0 表示「使用预设贪睡时间」；>0 是「选择贪睡时间」弹窗里选中的分钟数。
          onSnooze = { minutes ->
            AtkAlarmSound.stop()
            stopService(Intent(this@AtkAlarmActivity, AtkAlarmService::class.java))
            sendBroadcast(Intent(this, AtkReceiver::class.java).apply {
              action = AtkEngine.ACTION_SNOOZE
              putExtra(AtkEngine.EXTRA_ID, id)
              if (minutes > 0) putExtra(AtkEngine.EXTRA_SNOOZE_MINUTES, minutes)
            })
            AtkAlarmState.reset()
            finish()
          },
          onStop = {
            AtkAlarmSound.stop()
            stopService(Intent(this@AtkAlarmActivity, AtkAlarmService::class.java))
            engine.dismiss(id)
            AtkAlarmState.reset()
            finish()
          },
        )
      }
    }
  }

  private fun startAlarmService(id: Long, force: Boolean) {
    val svc = Intent(this, AtkAlarmService::class.java).apply {
      putExtra(AtkAlarmService.EXTRA_ACTION, AtkAlarmService.ACTION_START)
      putExtra(AtkEngine.EXTRA_ID, id)
      putExtra(AtkAlarmService.EXTRA_FORCE, force)
    }
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
      AtkDiag.log(this, "执行界面: 前台服务启动请求已发出 id=$id")
    } catch (e: Exception) {
      AtkDiag.log(this, "执行界面: 前台服务启动被拒 ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  /** Read the firing task, retrying a few times to survive a cold-start SQLite hiccup. */
  private fun loadItem(id: Long): AtkItem? {
    if (id < 0) return null
    var lastErr: String? = null
    for (attempt in 0 until 3) {
      try {
        val item = AtkStore(applicationContext).get(id)
        if (item != null) return item
        lastErr = "数据库无此 id"
      } catch (e: Exception) {
        lastErr = "${e.javaClass.simpleName}: ${e.message}"
      }
      if (attempt < 2) {
        try {
          Thread.sleep(150)
        } catch (e: InterruptedException) {
          Thread.currentThread().interrupt()
        }
      }
    }
    return null
  }

  private fun acquireWakeLock(lightScreen: Boolean) {
    if (wakeLock != null) return
    try {
      val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
      // 3.6.4：不点亮屏幕模式（lightScreen=false）不获取屏幕唤醒锁，从根本上避免主动点亮屏幕。
      if (!lightScreen) {
        AtkDiag.log(this, "执行界面: 不点亮屏幕模式，跳过屏幕唤醒锁")
        wakeLock = null
        return
      }
      // 3.3.0 根因修复：本机 ColorOS 在 Activity 由前台服务用 startActivity 直接拉起时，会无视
      // setTurnScreenOn / FLAG_TURN_SCREEN_ON 的「亮屏」提示——Activity 虽已创建并 onResume（日志
      // 可见），屏幕却一直是黑的。SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP 是跨 OEM 真正能
      // 强制点亮屏幕的做法：在 Activity 创建时（屏幕还关着）获取它，就立刻把显示点亮并保持常亮，
      // 直到用户关闭闹钟（onDestroy 释放）。FLAG_KEEP_SCREEN_ON 已挂在 window 上，配合它保持亮屏。
      wakeLock = pm.newWakeLock(
        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
        "AddinTimer:alarm_face",
      ).apply { setReferenceCounted(false); acquire(20 * 60 * 1000L) }
      AtkDiag.log(this, "执行界面: 已获取屏幕唤醒锁（亮屏+唤醒）")
    } catch (e: Exception) {
      wakeLock = null
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    val newId = intent.getLongExtra(AtkEngine.EXTRA_ID, -1L)
    faceId.value = newId
    faceForce.value = intent.getBooleanExtra(AtkEngine.EXTRA_FORCE, false)
    faceMuted.value = intent.getBooleanExtra(AtkEngine.EXTRA_MUTED, false)
    AtkDiag.log(this, "执行界面: onNewIntent id=$newId 静音=${faceMuted.value}")
    val item = loadItem(newId) ?: return
    if (!faceMuted.value) AtkAlarmSound.play(this, item)
    startAlarmService(newId, faceForce.value)
  }

  override fun onResume() {
    super.onResume()
    val interactive = try {
      val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) pm.isInteractive
      else @Suppress("DEPRECATION") pm.isScreenOn
    } catch (e: Exception) { false }
    AtkDiag.log(this, "执行界面: onResume 已可见 id=${faceId.value} 亮屏=$interactive")
    AtkAlarmState.faceVisible = true
  }

  override fun onDestroy() {
    // Do NOT stop the tone here: the foreground service (and this surface's singleton player) may
    // legitimately keep ringing after the activity is dismissed. The explicit 终止 / 静音 / 贪睡
    // buttons stop it. A 10-minute hard cap in AtkAlarmSound bounds the worst case.
    AtkDiag.log(this, "执行界面: onDestroy id=${faceId.value}")
    AtkAlarmState.faceVisible = false
    try {
      if (wakeLock?.isHeld == true) wakeLock?.release()
    } catch (e: Exception) {
    }
    wakeLock = null
    super.onDestroy()
  }
}

/**
 * The original full-screen 任务执行界面: title strip, date/lunar/clock, task name, bottom actions.
 * 3.7.2：所有动作按钮一律「图标 + 文字」，静音后剩下的贪睡 / 终止也保留文字；
 * 滑动方式两端是同样「图标 + 文字」的贪睡 / 终止按钮，中间滑块可真实左右拖动选择。
 * 手动贪睡 = 选择贪睡时间时弹出时长列表；终止按「终止确认」参数弹出警告。
 */
@Composable
private fun AlarmFace(
  item: AtkItem?,
  muted: Boolean,
  onMute: () -> Unit,
  onSnooze: (Int) -> Unit,
  onStop: () -> Unit,
) {
  val now = LocalDateTime.now()
  val solar = LocalDate.now()
  val lunar = try { Lunar.fromSolar(solar) } catch (e: Exception) { null }
  val lunarText = if (lunar != null) {
    "阴历" + (if (lunar[3] == 1) "闰" else "") +
      Lunar.monthName(lunar[1]) + Lunar.dayLabel(lunar[2])
  } else {
    ""
  }

  val context = LocalContext.current
  // 3.6.5：翻转感应（act[18]）已移交前台服务 AtkAlarmService 统一监听，本界面不再读取。
  val uiStyle = AtkItem.intOf(item?.actValue(26) ?: "1") // 0 滑动方式 / 1 按钮方式
  val answerProblem = AtkItem.intOf(item?.actValue(21) ?: "0") // 0 关闭 / 1 简单 / 2 稍难
  // 3.7.1：act[24] 手动贪睡（0 选择贪睡时间 / 1 使用预设贪睡时间），act[16] 终止确认。
  val handPickSnooze = AtkItem.intOf(item?.actValue(24) ?: "0") == 0
  val confirmStop = AtkItem.intOf(item?.actValue(16) ?: "1") != 0
  // 原版「选择贪睡时间」列表是从长到短：45 / 30 / 15 / 10 / 5 / 3 分钟。
  val snoozeOptions = AtkOptions.SNAP_DUR.asReversed()
  val topText = context
    .getSharedPreferences("atk_settings", Context.MODE_PRIVATE)
    .getString("top_text", "AddinTimer Simplify your life") ?: "AddinTimer Simplify your life"

  var mathOpen by remember { mutableStateOf(false) }
  var mathProblem by remember { mutableStateOf<Pair<String, Int>?>(null) }
  var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
  var snoozePickerOpen by remember { mutableStateOf(false) }
  var stopConfirmOpen by remember { mutableStateOf(false) }

  // 点击 终止 / 静音 时，若开启算术题解锁，先弹题，答对才执行。
  fun doAction(action: () -> Unit) {
    if (answerProblem > 0) {
      pendingAction = action
      mathProblem = makeMathProblem(answerProblem)
      mathOpen = true
    } else {
      action()
    }
  }

  // 3.7.1：三个动作都先过算术题门控，再按各自参数决定是否弹二级对话框。
  fun requestMute() = doAction(onMute)
  fun requestSnooze() = doAction {
    if (handPickSnooze) snoozePickerOpen = true else onSnooze(0)
  }
  fun requestStop() = doAction {
    if (confirmStop) stopConfirmOpen = true else onStop()
  }

  // 3.6.5：翻转感应（act[18]）已移至前台服务 AtkAlarmService 统一处理，使「不亮屏」模式下也能
  // 翻转贪睡 / 静音（此前放在 Activity 内，不亮屏时不创建 Activity 而失效）。此处不再重复注册，
  // 避免亮屏模式下服务与界面双重触发。

  // Android 15+ enforces edge-to-edge: without these paddings the title strip collides with
  // the status bar and the bottom buttons sit underneath the 3-button navigation bar.
  Box(
    Modifier
      .fillMaxSize()
      .background(Color(0xFF171717))
      .statusBarsPadding()
      .navigationBarsPadding(),
  ) {
    Canvas(Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      drawPath(
        Path().apply {
          moveTo(0f, h * 0.22f); lineTo(w / 2f, h * 0.42f); lineTo(0f, h * 0.62f); close()
        },
        color = Color(0xFF242424),
      )
      drawPath(
        Path().apply {
          moveTo(w, h * 0.22f); lineTo(w / 2f, h * 0.42f); lineTo(w, h * 0.62f); close()
        },
        color = Color(0xFF202020),
      )
    }
    Column(Modifier.fillMaxSize()) {
      // 3.6.4：顶部文字可自定义（设置项 top_text），默认为 "AddinTimer Simplify your life"。
      Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Image(
          painter = painterResource(com.lentikr.reminder.R.drawable.ic_atk_stat),
          contentDescription = null,
          colorFilter = ColorFilter.tint(AtkSkin.green),
          modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(8.dp))
        if (topText.isNotBlank()) {
          Text(topText, color = Color.White, fontSize = 17.sp)
        }
      }
      Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF4A4A4A)))
      Spacer(Modifier.height(14.dp))
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        verticalAlignment = Alignment.Top,
      ) {
        Column(Modifier.weight(1f)) {
          Text(
            solar.format(DateTimeFormatter.ofPattern("yyyy/M/d")),
            color = Color.White, fontSize = 19.sp,
          )
          Spacer(Modifier.height(4.dp))
          Text(lunarText, color = Color.White, fontSize = 17.sp)
          Spacer(Modifier.height(4.dp))
          Text(
            solar.format(DateTimeFormatter.ofPattern("EEEE", Locale.CHINA)),
            color = Color.White, fontSize = 17.sp,
          )
        }
        Text(
          now.format(DateTimeFormatter.ofPattern("HH:mm")),
          color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Light,
        )
      }
      Spacer(Modifier.height(18.dp))
      Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF3A3A3A)))
      Spacer(Modifier.height(48.dp))
      Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
          item?.name?.ifBlank { "定时提醒" } ?: "定时提醒",
          color = Color.White, fontSize = 26.sp,
        )
      }
      if (!item?.message.isNullOrBlank()) {
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
          Text(item?.message ?: "", color = Color(0xFFCFCFCF), fontSize = 17.sp)
        }
      }
      Spacer(Modifier.weight(1f))
      // 3.7.3：滑动方式恢复原版「↑ 静音」，静音后只剩贪睡 / 终止两个带文字的按钮；
      // 按钮方式静音后同样只去掉静音按钮。三条动作路径都受静音时长保护，到点会重新响铃。
      if (uiStyle == 0) {
        AlarmFaceSlider(
          onSnooze = { requestSnooze() },
          onStop = { requestStop() },
          onMute = { requestMute() },
          muted = muted,
        )
      } else {
        Row(
          Modifier
            .fillMaxWidth()
            .height(68.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF1A1A1A))))
            .border(1.dp, Color(0xFF555555)),
        ) {
          if (!muted) {
            AlarmFaceButton("♪", "静音", Modifier.weight(1f)) { requestMute() }
            AlarmFaceDivider()
          }
          AlarmFaceButton("◷", "贪睡", Modifier.weight(1f)) { requestSnooze() }
          AlarmFaceDivider()
          AlarmFaceButton("ⓘ", "终止", Modifier.weight(1f)) { requestStop() }
        }
      }
    }
  }

  // 3.6.4：算术题解锁弹窗（act[21]）。答对才执行 终止 / 静音 / 贪睡。
  if (mathOpen) {
    val problem = mathProblem
    if (problem != null) {
      AtkInputDialog(
        title = "算术题解锁",
        initial = "",
        numeric = true,
        message = problem.first,
        onConfirm = { t ->
          mathOpen = false
          if (t.toIntOrNull() == problem.second) {
            pendingAction?.invoke()
            pendingAction = null
          } else {
            Toast.makeText(context, "答案错误，请重试", Toast.LENGTH_SHORT).show()
          }
        },
        onDismiss = { mathOpen = false; pendingAction = null },
      )
    }
  }

  // 3.7.1：手动贪睡 = 选择贪睡时间。原版是深色列表，从长到短，点一行立即生效。
  if (snoozePickerOpen) {
    AtkDarkListDialog(
      options = snoozeOptions,
      onPick = { idx ->
        snoozePickerOpen = false
        val n = snoozeOptions[idx].filter { it.isDigit() }.toIntOrNull() ?: 3
        onSnooze(n.coerceIn(1, 60))
      },
      onDismiss = { snoozePickerOpen = false },
    )
  }

  // 3.7.1：终止确认（act[16] = 要求确认）。文案与原版一致。
  if (stopConfirmOpen) {
    AtkDarkConfirmDialog(
      title = "警告",
      body = "终止提醒，不再贪睡？",
      confirmText = "确定",
      dismissText = "取消",
      onConfirm = { stopConfirmOpen = false; onStop() },
      onDismiss = { stopConfirmOpen = false },
    )
  }
}

/** 3.6.4：生成算术题（act[21]：1=简单 加法；2=稍难 乘法），返回 "题目" 与正确答案。 */
private fun makeMathProblem(level: Int): Pair<String, Int> {
  val rnd = java.util.Random()
  return if (level >= 2) {
    val a = rnd.nextInt(9) + 2 // 2..10
    val b = rnd.nextInt(9) + 2
    Pair("$a × $b = ?", a * b)
  } else {
    val a = rnd.nextInt(15) + 6 // 6..20
    val b = rnd.nextInt(a) // 0..a
    Pair("$a + $b = ?", a + b)
  }
}

@Composable
private fun AlarmFaceDivider() {
  Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFF555555)))
}

/**
 * 3.7.2：所有动作按钮一律「绿色圆形图标 + 文字」，包括静音后剩下的贪睡 / 终止，
 * 以及滑动方式两端的目标按钮。移除 3.7.1 的 showLabel 开关，避免以后再把文字关掉。
 */
@Composable
private fun AlarmFaceButton(
  symbol: String,
  label: String,
  modifier: Modifier,
  onClick: () -> Unit,
) {
  Box(
    modifier.fillMaxHeight().clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      FaceGlyph(symbol)
      Spacer(Modifier.width(6.dp))
      Text(label, color = Color(0xFFDDDDDD), fontSize = 14.sp)
    }
  }
}

/**
 * 3.7.3：原版滑动条 —— 两端是与按钮方式相同的「图标 + 文字」按钮，中间灰色滑块可真实左右拖动。
 * 拖过阈值松手即执行（左 = 贪睡、右 = 终止），幅度不足则回弹到中间；两端按钮也可直接点击。
 * 「↑ 上滑静音」按原版恢复：静音后不再显示静音入口，只剩贪睡 / 终止两个选项，
 * 且服务会在「静音时长」到点时重新响铃。
 */
@Composable
private fun AlarmFaceSlider(
  onSnooze: () -> Unit,
  onStop: () -> Unit,
  onMute: () -> Unit,
  muted: Boolean,
) {
  var dragX by remember { mutableStateOf(0f) }
  var trackWidth by remember { mutableStateOf(0f) }
  // 滑块最多移到左右目标区中心（整条宽度的 1/3），越过 55% 即判定为已选择。
  val maxX = if (trackWidth > 0f) trackWidth / 3f else 0f
  val threshold = maxX * 0.55f
  Box(
    Modifier
      .fillMaxWidth()
      .height(120.dp)
      .background(Brush.verticalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF1A1A1A))))
      .border(1.dp, Color(0xFF555555))
      .onSizeChanged { trackWidth = it.width.toFloat() }
      .pointerInput(maxX, threshold, muted) {
        var dx = 0f
        var dy = 0f
        detectDragGestures(
          onDragStart = { dx = 0f; dy = 0f },
          onDrag = { _, delta ->
            dx += delta.x
            dy += delta.y
            if (maxX > 0f) dragX = (dragX + delta.x).coerceIn(-maxX, maxX)
          },
          onDragEnd = {
            val finalX = dragX
            dragX = 0f
            if (!muted && dy < -60f && dy * dy > dx * dx) {
              onMute()
            } else {
              when (slideChoice(finalX, threshold)) {
                SlideChoice.SNOOZE -> onSnooze()
                SlideChoice.STOP -> onStop()
                SlideChoice.NONE -> Unit
              }
            }
          },
          onDragCancel = { dragX = 0f },
        )
      },
  ) {
    Column(Modifier.fillMaxSize()) {
      Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
        AlarmFaceButton("◷", "贪睡", Modifier.weight(1f)) { onSnooze() }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
          Box(
            Modifier
              .graphicsLayer { translationX = dragX }
              .size(38.dp)
              .clip(CircleShape)
              .background(Color(0xFF6B6B6B))
              .border(1.dp, Color(0xFF9C9C9C), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Text("◷", color = Color(0xFFE0E0E0), fontSize = 20.sp)
          }
        }
        AlarmFaceButton("ⓘ", "终止", Modifier.weight(1f)) { onStop() }
      }
      Text(
        if (muted) "← 贪睡    拖动滑块    终止 →"
        else "↑ 静音    ← 贪睡    终止 →",
        color = Color(0xFFCFCFCF),
        fontSize = 13.sp,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp),
      )
    }
  }
}

/** 原版执行界面底部的绿色圆形图标，与文字一起组成动作按钮。 */
@Composable
private fun FaceGlyph(symbol: String) {
  Box(
    Modifier
      .size(34.dp)
      .clip(CircleShape)
      .border(2.dp, AtkSkin.green, CircleShape),
    contentAlignment = Alignment.Center,
  ) {
    Text(symbol, color = AtkSkin.green, fontSize = 20.sp)
  }
}
