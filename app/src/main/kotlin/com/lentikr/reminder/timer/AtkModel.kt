package com.lentikr.reminder.timer

import cn.nnci.addintimer.Lunar
import cn.nnci.addintimer.Rule
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * Binary-level reconstruction of AddinTimer 2.1G's per-timer settings.
 *
 * Every label and every spinner entry below was extracted from the original APK's
 * resources.arsc (string + array tables), and every field index from the disassembly of
 * GSW/AddinTimer/bu (base fields), ko (28-field rule string) and ad (27 ALARM action
 * parameters). Nothing here is guessed.
 */
object AtkOptions {
  val MODES = listOf("按周循环", "指定日期", "按天循环", "按年月循环", "按阴历循环", "倒计时")
  val MODE_SHORT = listOf("按周", "指定", "按天", "按月", "阴历", "倒计")
  val WEEK_DAYS = listOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
  val WEEK_SHORT = listOf("日", "一", "二", "三", "四", "五", "六")
  val MONTHS = listOf("一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月")
  val MONTH_DAYS = (1..31).map { it.toString() } + "最后一天"
  val MONTH_WEEKS = listOf("第一个", "第二个", "第三个", "第四个", "最后一个")
  val MONTH_TYPE = listOf("按天计算", "按周计算")
  val LUNAR_MONTHS = listOf("正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月")
  val LUNAR_DAYS = listOf(
    "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
    "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
    "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十", "最后一天",
  )
  val HOUR_LOOP_ENABLE = listOf("不启用", "启用")
  // 3.8.4：生日 / 纪念日提前提醒天数（最后一项为自定义 1–60 天）
  val ADVANCE_DAYS = listOf("不提前", "提前1天", "提前3天", "提前7天", "提前15天", "提前30天", "自定义")

  // "其他设置" on the 时间设置 tab
  val ACT_TIP = listOf("无通知立即执行", "倒计时等待通知")
  val AUTO_DEL = listOf("无动作", "立即删除")
  val SHOW_WIDGET = listOf("不允许显示在部件中", "允许显示在部件中")
  val CONFIRM_EXEC = listOf("无例外", "停止执行", "延迟5分钟执行")

  // 参数设置 tab (ALARM)
  val RING_TIME = listOf("不播报", "播报1次", "播报2次", "播报3次", "播报4次", "播报5次")
  val RING_SORT = listOf("音乐前", "音乐中")
  val RING_MODE = listOf("中文男生", "中文女生", "英文女生")
  val RING_DELAY = listOf("无延迟", "延迟5秒", "延迟10秒", "延迟15秒", "延迟20秒", "延迟25秒", "延迟30秒", "延迟35秒", "延迟40秒")
  val RING_INTERVAL = listOf("连续播报", "间隔10秒", "间隔20秒", "间隔30秒")
  val RING_TYPE = listOf("系统铃声", "媒体库", "随机音乐", "指定音乐", "录制音乐")
  val RING_REPEAT = (1..10).map { "重复${it}次" }
  val RING_VOL = listOf("不改变") + (1..10).map { "${it * 10}%" }
  val RING_VOL_STEP = listOf("立即") + (1..9).map { "渐响${it * 10}秒" }
  val FORCE_SPEAKER = listOf("关闭（保持当时模式）", "打开（忽略耳机模式）")
  val VIBRATE = listOf("无振动", "跟随音乐起停", "音乐前振动10秒", "音乐前振动20秒", "音乐前振动30秒")
  val SNAP_DUR = listOf("3分钟", "5分钟", "10分钟", "15分钟", "30分钟", "45分钟")
  val SNAP_REPEAT = listOf("无") + (1..10).map { "${it}次" }
  val LOCK_TYPE = listOf("不点亮屏幕", "点亮屏幕但不解锁", "点亮屏幕并解锁")
  val TIP_CLOSE = listOf("无确认", "要求确认")
  val SENSOR_LIGHT = listOf("关闭", "启动")
  val SENSOR_GRAVITY = listOf("关闭", "翻转贪睡", "翻转静音")
  val ANSWER_PROBLEM = listOf("关闭", "简单", "稍难")
  val STOP_STYLE = listOf("无", "点击滑块", "双击滑块")
  val BROADCAST_CONTENT = listOf("开始音", "年月日", "星期", "上下午", "时分")
  val HAND_SNAP = listOf("选择贪睡时间", "使用预设贪睡时间")
  val POWER_STYLE = listOf("暂停提醒", "自动贪睡")
  // 3.6.9：电源键按下 = 暂停提醒时，暂停多久后自动继续执行本次任务（不再是「一停了之」）。
  val PAUSE_DUR = listOf("1分钟", "2分钟", "3分钟", "5分钟", "10分钟", "15分钟", "30分钟")
  // 3.7.3：静音（按钮 / 翻转 / 上滑）多久后重新执行任务，避免「静音后睡着就再也不响」。
  val MUTE_DUR = listOf("1分钟", "2分钟", "3分钟", "5分钟", "10分钟", "15分钟", "30分钟")
  val UI_STYLE = listOf("滑动方式", "按钮方式")

  val KINDS = listOf(
    "ALARM" to "定时提醒",
    "HOURRING" to "整点报时",
    "FM" to "定时飞行",
    "SCENE" to "情景模式",
    "WIFI" to "定时Wifi",
    "BT" to "定时蓝牙",
    "WALLPAPER" to "定时壁纸",
    "RUNAPP" to "定时程序",
    "CALL" to "定时呼叫",
    "REBOOT" to "定时重启",
    "SHUTDOWN" to "定时关机",
    "SMS" to "定时短信",
    "AUDIOREC" to "定时录音",
    "TAKEPIC" to "定时拍照",
  )
}

/** One row on the 参数设置 tab. Indices match GSW/AddinTimer/ad.a(String). */
data class ActSpec(
  val index: Int,
  val label: String,
  val kind: FieldKind,
  val options: List<String> = emptyList(),
  val section: String = "",
)

enum class FieldKind { SELECT, TEXT, NUMBER, MULTI }

object AlarmSpec {
  const val SECTION_NOTIFY = "通知设置"
  const val SECTION_SNOOZE = "贪睡设置"
  const val SECTION_UI = "界面设置"
  const val SECTION_OTHER = "其他设置"

  /**
   * Order follows the original 参数设置 screen: 通知设置 → 贪睡设置 → 界面设置,
   * then 其他设置 with the remaining fields (they stay writable but are scrolled out of sight
   * on the original screen too). Indices 19/20 are internal counters: not shown, never dropped.
   */
  val FIELDS: List<ActSpec> = listOf(
    // 通知设置（8 项，顺序与原版截图一致）
    ActSpec(1, "播报时间", FieldKind.SELECT, AtkOptions.RING_TIME, SECTION_NOTIFY),
    ActSpec(6, "铃声类型", FieldKind.SELECT, AtkOptions.RING_TYPE, SECTION_NOTIFY),
    ActSpec(7, "选择路径", FieldKind.TEXT, section = SECTION_NOTIFY),
    ActSpec(8, "重复次数", FieldKind.SELECT, AtkOptions.RING_REPEAT, SECTION_NOTIFY),
    ActSpec(9, "音量大小", FieldKind.SELECT, AtkOptions.RING_VOL, SECTION_NOTIFY),
    ActSpec(10, "渐响模式", FieldKind.SELECT, AtkOptions.RING_VOL_STEP, SECTION_NOTIFY),
    ActSpec(11, "强制外放", FieldKind.SELECT, AtkOptions.FORCE_SPEAKER, SECTION_NOTIFY),
    ActSpec(12, "振动类型", FieldKind.SELECT, AtkOptions.VIBRATE, SECTION_NOTIFY),
    // 贪睡设置
    ActSpec(13, "预设时间", FieldKind.SELECT, AtkOptions.SNAP_DUR, SECTION_SNOOZE),
    ActSpec(14, "自动贪睡", FieldKind.SELECT, AtkOptions.SNAP_REPEAT, SECTION_SNOOZE),
    // 界面设置
    ActSpec(15, "屏幕模式", FieldKind.SELECT, AtkOptions.LOCK_TYPE, SECTION_UI),
    ActSpec(18, "翻转感应", FieldKind.SELECT, AtkOptions.SENSOR_GRAVITY, SECTION_UI),
    ActSpec(26, "界面样式", FieldKind.SELECT, AtkOptions.UI_STYLE, SECTION_UI),
    ActSpec(21, "算术题解锁", FieldKind.SELECT, AtkOptions.ANSWER_PROBLEM, SECTION_UI),
    ActSpec(25, "电源键按下", FieldKind.SELECT, AtkOptions.POWER_STYLE, SECTION_UI),
    // 3.6.9：新增的扩展字段（索引 27，超出原版 27 个 ALARM 参数）。原版读 param 时按固定下标取
    // 前 27 个，多出的这一项会被忽略，因此导出/导入旧数据不丢字段；本 App 解析时保留全部字段。
    // 仅当 act[25] 选中「暂停提醒」时显示（见 AtkEditUi）。
    ActSpec(27, "暂停时长", FieldKind.SELECT, AtkOptions.PAUSE_DUR, SECTION_UI),
    // 3.7.3：新增扩展字段 act[28]。静音后超过该时长会像贪睡一样重新执行任务。
    // 用户明确：只需本 App 100% 可读旧版 AddinTimer 备份，不要求新版备份能被旧版读取；
    // 旧数据没有这两个扩展字段时由 AtkEngine 按默认值兜底，不会丢任何原有字段。
    ActSpec(28, "静音时长", FieldKind.SELECT, AtkOptions.MUTE_DUR, SECTION_UI),
    ActSpec(24, "手动贪睡", FieldKind.SELECT, AtkOptions.HAND_SNAP, SECTION_UI),
    ActSpec(16, "终止确认", FieldKind.SELECT, AtkOptions.TIP_CLOSE, SECTION_UI),
    // 其他设置
    ActSpec(0, "提醒备注", FieldKind.TEXT, section = SECTION_OTHER),
  )

  /**
   * Indices that exist in the original 27-field ALARM parameter list but are NOT shown on the
   * original 参数设置 screen (播报位置 / 声音模式 / 延迟时间 / 间隔时间 / 光线感应器 /
   * 暂停方式 / 播报内容 / 内部计数). They are still read, preserved and written back verbatim
   * so importing or editing a task never loses data.
   */
  val HIDDEN_INDICES: Set<Int> = setOf(2, 3, 4, 5, 17, 19, 20, 22, 23)

  /** Defaults from GSW/AddinTimer/ad.<init>(). */
  val DEFAULTS: List<String> = listOf(
    "", // 0  y 提醒备注
    "0", // 1  a
    "1", // 2  b
    "0", // 3  d
    "1", // 4  e
    "1", // 5  f
    "1", // 6  g
    "缺省铃音", // 7 h
    "0", // 8  i
    "8", // 9  j
    "1", // 10 k
    "0", // 11 l
    "2", // 12 m
    "2", // 13 n
    "1", // 14 o
    "2", // 15 p
    "1", // 16 q
    "0", // 17 t
    "0", // 18 u
    "0", // 19 z
    "0", // 20 A
    "0", // 21 v
    "2", // 22 w
    "0,4", // 23 c 播报内容多选
    "0", // 24 s
    "0", // 25 r
    "0", // 26 x
    "2", // 27 扩展：暂停时长索引（默认「3分钟」），旧数据缺此项时 AtkEngine.pauseMinutes 兜底为 3 分钟
    "2", // 28 扩展：静音时长索引（默认「3分钟」），旧数据缺此项时 AtkEngine.muteMinutes 兜底为 3 分钟
  )
}

/**
 * A single timer. `param` is exactly the AddinTimer `timer.param` text:
 * `<KIND>|<14 base fields joined by $>|<action parameters joined by |>`.
 */
class AtkItem {
  var id: Long = -1L
  var kind: String = "ALARM"
  var base: MutableList<String> = defaultBase().toMutableList()
  var rule: Rule = Rule()
  var act: MutableList<String> = ArrayList()
  /** Original text kept for diagnostics; a damaged row is never silently rewritten. */
  var rawParam: String = ""
  var parseError: String = ""

  var name: String
    get() = base[2]
    set(v) { base[2] = v }
  var hour: Int
    get() = intOf(base[3])
    set(v) { base[3] = v.toString() }
  var minute: Int
    get() = intOf(base[4])
    set(v) { base[4] = v.toString() }
  var second: Int
    get() = intOf(base[12])
    set(v) { base[12] = v.toString() }
  var enabled: Boolean
    get() = intOf(base[10]) != 0
    set(v) { base[10] = if (v) "1" else "0" }
  var page: Int
    get() = intOf(base[1])
    set(v) { base[1] = v.toString() }
  var nextMs: Long
    get() = try { base[6].toLong() } catch (e: Exception) { 0L }
    set(v) { base[6] = if (v > 0) v.toString() else "" }

  // 其他设置 on 时间设置 tab
  var preNotify: Int
    get() = intOf(base[8])
    set(v) { base[8] = v.toString() }
  var showWidget: Int
    get() = intOf(base[11])
    set(v) { base[11] = v.toString() }
  var afterAction: Int
    get() = intOf(base[13])
    set(v) { base[13] = v.toString() }

  // 时循环设置 (ko.y / ko.z / A / B)
  var hourLoop: Int
    get() = rule.endEnable
    set(v) { rule.endEnable = v }
  var loopMinutes: Int
    get() = rule.cycleMinutes
    set(v) { rule.cycleMinutes = v }
  var loopEndH: Int
    get() = rule.cycleEndH
    set(v) { rule.cycleEndH = v }
  var loopEndM: Int
    get() = rule.cycleEndM
    set(v) { rule.cycleEndM = v }

  var message: String
    get() = if (kind == "ALARM" && act.size > 0) act[0] else ""
    set(v) { if (kind == "ALARM" && act.size > 0) act[0] = v }

  var ringtone: String
    get() = if (kind == "ALARM" && act.size > 7) act[7] else ""
    set(v) { if (kind == "ALARM" && act.size > 7) act[7] = v }

  fun kindLabel(): String {
    for ((k, label) in AtkOptions.KINDS) if (k == kind) return label
    return kind
  }

  /** Bottom tabs of the original main screen are stored as 100..103 in base[1]. */
  fun pageIndex(): Int = (page - 100).coerceIn(0, AtkTags.MAX - 1)
  fun moveToPage(index: Int) { page = 100 + index.coerceIn(0, AtkTags.MAX - 1) }

  /** "[按周] 一,二,三,四,五" style second line used by the original list rows. */
  fun summary(): String = try {
    val r = rule
    when (r.mode) {
      Rule.MODE_WEEK -> {
        val days = parseIndexList(r.weekdays).sorted()
          .joinToString(",") { AtkOptions.WEEK_SHORT[it.coerceIn(0, 6)] }
        "[按周] " + days.ifEmpty { "未选择" }
      }
      Rule.MODE_ONCE -> "[指定] " + String.format(
        Locale.CHINA, "%04d-%02d-%02d", r.sy, r.sm, r.sd,
      ) + advanceSuffix(r)
      Rule.MODE_DAYS -> "[按天] " + if (r.interval <= 1) "每天" else "每 ${r.interval} 天"
      Rule.MODE_YEAR_MONTH -> {
        // 3.7.8：原版列表会把具体日期一起显示出来。只显示月份时，像「8月8日」这种
        // 每年只有一天的生日任务看不出是哪一天，必须把 monthDays / 指周规则也拼上。
        val months = parseIndexList(r.months).sorted()
        val monthText = months.joinToString(",") { "${it + 1}月" }.ifEmpty { "未选择" }
        val detail = if (r.byWeek == 1) {
          val weeks = parseIndexList(r.nthWeek).sorted()
          val weekdays = parseIndexList(r.nthWeekday).sorted()
          val nthText = weeks.joinToString(",") { if (it == 4) "最后" else "第${it + 1}个" }
          val weekdayText = weekdays.joinToString(",") { "周" + AtkOptions.WEEK_SHORT[it.coerceIn(0, 6)] }
          if (weeks.isEmpty() || weekdays.isEmpty()) "" else "$nthText$weekdayText"
        } else {
          parseIndexList(r.monthDays).sorted().joinToString(",") { d ->
            if (d == 30 || d == 31) "月末" else "${d + 1}日"
          }
        }
        "[按月] " + monthText + detail + advanceSuffix(r)
      }
      Rule.MODE_LUNAR -> "[阴历] " +
        (if (r.lunarLeap == 1) "闰" else "") +
        Lunar.monthName(r.lunarMonth) + Lunar.dayLabel(r.lunarDay) + advanceSuffix(r)
      Rule.MODE_TARGET -> if (r.hourCycle != 0) {
        // 3.8.1：「从现在开始」是一次性倒计时，执行靠 cdMinutes + 保存时刻锚点
        // nextMs（见 nextMillis / 编辑页 onOk）。目标日期 ey/em/ed 不参与计算，
        // 导入的旧任务里常残留 2020 之类日期，显示它会误导，改为显示倒计时分钟数。
        "[倒计时] ${r.cdMinutes.coerceAtLeast(1)}分钟后"
      } else {
        "[倒计时] " + String.format(
          Locale.CHINA, "%04d-%02d-%02d", r.ey, r.em, r.ed,
        )
      }
      else -> ""
    }
  } catch (e: Exception) {
    ""
  }

  /** 3.8.4：首页列表摘要末尾标出提前天数，避免同名生日任务分不清。 */
  private fun advanceSuffix(r: Rule): String {
    val days = r.effectiveAdvanceDays()
    return if (days > 0) " · 提前${days}天" else ""
  }

  fun param(): String {
    if (kind == "ALARM") ensureAlarmAct()
    base[5] = rule.serialize()
    val sb = StringBuilder()
    sb.append(kind).append('|')
    sb.append(base.joinToString("$"))
    for (a in act) sb.append('|').append(a)
    return sb.toString()
  }

  fun ensureAlarmAct() {
    if (kind != "ALARM") return
    if (act.size < 27) {
      for (i in act.size until 27) act.add(AlarmSpec.DEFAULTS[i])
    }
  }

  fun actValue(i: Int): String = if (i in act.indices) act[i] else ""
  fun setAct(i: Int, v: String) {
    if (kind == "ALARM") ensureAlarmAct()
    while (act.size <= i) act.add("")
    act[i] = v
  }

  companion object {
    fun intOf(s: String): Int = try { s.trim().toInt() } catch (e: Exception) { 0 }

    fun defaultBase(): List<String> = listOf(
      "-1",  // 0 original id
      "100", // 1 page
      "",    // 2 name
      "8",   // 3 hour
      "0",   // 4 minute
      "",    // 5 rule string
      "",    // 6 next execution time (ms)
      "1",   // 7 O
      "0",   // 8 P 执行前通知 (bu.P)
      "0",   // 9 G 页内排序
      "1",   // 10 M 激活标志
      "1",   // 11 Q 桌面小部件 (bu.Q)
      "0",   // 12 秒
      "0",   // 13 R 执行后动作 (bu.R)
    )

    // Pattern.quote is essential: Pattern.LITERAL + "\\|" matches a literal backslash
    // followed by '|', NOT '|'. That mistake silently corrupted every saved/imported row.
    private val BAR = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote("|"))
    private val DOLLAR = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote("$"))

    /** Java-style split with limit=-1: trailing empty fields are preserved (lossless round-trip). */
    fun parse(id: Long, raw: String): AtkItem {
      val it = AtkItem()
      it.id = id
      it.rawParam = raw
      try {
        val seg = BAR.split(raw, -1)
        it.kind = if (seg.isNotEmpty() && seg[0].isNotEmpty()) seg[0] else "ALARM"
        val b: Array<String> = if (seg.size > 1) DOLLAR.split(seg[1], -1) else emptyArray<String>()
        val fields = ArrayList<String>(14)
        for (i in 0 until 14) fields.add(if (i < b.size) b[i] else defaultBase()[i])
        it.base = fields
        it.rule = Rule.parse(fields[5])
        for (i in 2 until seg.size) it.act.add(seg[i])
      } catch (e: Exception) {
        // One damaged row must never take down the whole app on startup.
        it.parseError = e.message ?: "unknown parse error"
        it.kind = "ALARM"
        it.base = defaultBase().toMutableList()
        it.base[2] = "(数据损坏)"
        it.rule = Rule()
        it.act = ArrayList()
      }
      if (it.kind == "ALARM") it.ensureAlarmAct()
      return it
    }

    /**
     * New item from the 提醒管理 group.
     * 0 = 定时提醒 (weekly), 1 = 快速提醒 (one shot), 2 = 整点报时 (hourly).
     */
    fun newAlarm(preset: Int = 0, page: Int = 0): AtkItem {
      val it = AtkItem()
      it.kind = "ALARM"
      it.hour = 8
      it.minute = 0
      // A new timer belongs to the tab it was created from (original behaviour).
      it.moveToPage(page)
      val r = Rule()
      it.rule = r
      when (preset) {
        1 -> {
          it.name = "快速提醒"
          r.mode = Rule.MODE_ONCE
          // 3.7.0：此前固定 08:00 + 今天，下午 / 晚上新建的「快速提醒」因日期时间已过而永不触发。
          // 改为「一分钟后」并正确处理跨零点（23:59 新建 → 次日 00:00）。
          val at = java.time.LocalDateTime.now().plusMinutes(1).withSecond(0).withNano(0)
          it.hour = at.hour
          it.minute = at.minute
          r.sy = at.year; r.sm = at.monthValue; r.sd = at.dayOfMonth
        }
        2 -> {
          it.name = "整点报时"
          r.mode = Rule.MODE_DAYS
          r.interval = 1
          val n = java.time.LocalDate.now()
          r.by = n.year; r.bm = n.monthValue; r.bd = n.dayOfMonth
          it.minute = 0
          it.hourLoop = 1
          it.loopMinutes = 60
          it.loopEndH = 23
          it.loopEndM = 59
        }
        else -> {
          it.name = "新定时器"
          r.mode = Rule.MODE_WEEK
          r.weekdays = "1,2,3,4,5"
        }
      }
      it.act = AlarmSpec.DEFAULTS.toMutableList()
      it.base[5] = it.rule.serialize()
      return it
    }
  }
}

/** Comma-separated 0-based index list used by AddinTimer for multi-select fields. */
fun parseIndexList(s: String): Set<Int> {
  if (s.isBlank()) return emptySet()
  val out = HashSet<Int>()
  for (p in s.split(",")) {
    val v = AtkItem.intOf(p)
    if (v >= 0) out.add(v)
  }
  return out
}

fun joinIndexList(set: Set<Int>): String = set.sorted().joinToString(",")

fun labelsOf(options: List<String>, selected: Set<Int>): String {
  if (selected.isEmpty()) return "未选择"
  return selected.sorted().filter { it in options.indices }.joinToString("、") { options[it] }
}

/**
 * 3.8.0：前台服务「占位通知」专用 id（见 [AtkAlarmService.bootstrapForeground]）。
 * 它必须落在 [AtkEngine.alarmNotificationId] 之外，否则真正响铃时的 startForeground 会被
 * 系统当成对同一条通知的刷新，全屏 intent 不再弹执行界面 —— 这正是 3.0.0 踩过的坑。
 * 闹钟通知区间是 910000 + id，故占位通知取一个远离该区间的固定值，并做静态断言。
 */
const val ATK_FGS_BOOTSTRAP_NOTIF_ID = 1_900_000_000

/** 3.8.0：占位通知 id 与任意任务 id 的闹钟通知都不冲突（JVM 单测可验证）。 */
fun fgsBootstrapIdNeverCollides(taskId: Long): Boolean =
  ATK_FGS_BOOTSTRAP_NOTIF_ID != (910000 + taskId.toInt())

/**
 * 3.7.6：排程时若启用任务已无任何未来执行时间，说明它已经彻底到期，
 * 必须自动改为未激活，避免首页仍显示绿色开关却永远不会响。
 *
 * 3.7.9（严重缺陷修复）：一次性任务（倒计时 / 指定日期）**到点触发的瞬间**
 * `nextMillis` 就已经归零——这正是它本次触发的原因。此时若在排程里立即把任务
 * 写库停用，随后才启动的前台服务 / 执行界面读到的是「已停用」，会走
 * `stopEverything()` / `finish()`，表现就是「到点不响、解锁后 APP 直接退出」。
 * 因此触发链路的重排程必须传入 `expiredAllowed=false`，只在冷启动 / 回到首页
 * 这类「本次响铃已经结束」的排程里才允许自动停用。
 */
fun shouldAutoDisableExpired(
  item: AtkItem,
  nextMillis: Long,
  expiredAllowed: Boolean = true,
): Boolean = expiredAllowed && item.enabled && nextMillis <= 0L

/**
 * 3.7.7：保存一次性任务（指定日期 / 倒计时目标日期）时，如果指定日期早于今天，
 * 或当前规则已无未来执行时间，应提示用户；用户仍保存时按未激活落库。
 *
 * 3.7.6 曾额外要求 item.enabled 且信任 nextMillis，实机上编辑已停用任务或引擎时间基准
 * 略有偏差时会漏弹；这里改为直接读规则日期，更贴近用户所说的「指定日期早于当前日期」。
 */
fun needsInactiveSaveWarning(
  item: AtkItem,
  nextMillis: Long,
  after: LocalDateTime = LocalDateTime.now(),
): Boolean {
  val r = item.rule
  if (r.mode != Rule.MODE_ONCE && r.mode != Rule.MODE_TARGET) return false
  // 倒计时「从现在开始」由保存时刻重新锚定，指定日期字段不参与。
  if (r.mode == Rule.MODE_TARGET && r.hourCycle != 0) return false
  // 3.8.3：LocalDate.of 必须在 try 内。导入的旧版数据可能缺规则字段（如目标日期为 0），
  // 此前它把异常直接抛给保存入口，「确定」一点就崩、本次编辑完全不落库——重启后任务
  // 自然找不到，表现为「新建的任务退出 APP 再进来就没有了」。
  val date = try {
    if (r.mode == Rule.MODE_ONCE) {
      LocalDate.of(r.sy, r.sm, r.sd)
    } else {
      LocalDate.of(r.ey, r.em, r.ed)
    }
  } catch (e: Exception) {
    // 3.8.3：非法日期（0 / 越界月日）不可能匹配任何未来时间，视作「已无未来执行时间」，
    // 走提示对话框由用户决定，绝不把异常抛给保存入口。
    return true
  }
  // 3.8.4：开启提前提醒后当天仍会再响一次，因此过期判断仍以目标日期为准（而非提前日）。
  val dateInPast = try { date.isBefore(after.toLocalDate()) } catch (e: Exception) { false }
  return dateInPast || nextMillis <= 0L
}
