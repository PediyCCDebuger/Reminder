package com.lentikr.reminder.timer

import cn.nnci.addintimer.Rule
import org.junit.Assert.assertEquals
import java.time.LocalDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the AddinTimer param format, sample states and lossless category moves. */
class AtkModelTest {

  @Test
  fun sampleParamsRoundTrip() {
    assertEquals(18, AtkSamples.PARAMS.size)
    for (raw in AtkSamples.PARAMS) {
      assertEquals(raw, AtkItem.parse(7L, raw).param())
    }
  }

  @Test
  fun builtInSamplesAreAllDisabled() {
    // The original AddinTimer ships its 18 examples switched OFF. Importing a backup must
    // never silently enable them.
    for (raw in AtkSamples.PARAMS) {
      assertFalse(AtkItem.parse(1L, raw).enabled)
    }
  }

  @Test
  fun samplesKeepTheirOriginalCategories() {
    val pages = AtkSamples.PARAMS.map { AtkItem.parse(1L, it).page }
    assertEquals(4, pages.count { it == 100 })   // 常用
    assertEquals(5, pages.count { it == 101 })   // 生活
    assertEquals(5, pages.count { it == 102 })   // 纪念日
    assertEquals(4, pages.count { it == 103 })   // 生日
  }

  @Test
  fun parseReallySplitsOnPipeAndDollar() {
    val item = AtkItem.parse(1L, AtkSamples.PARAMS[17]) // 早起床
    assertEquals("ALARM", item.kind)
    assertEquals("早起床", item.name)
    assertEquals(101, item.page)
    assertEquals(6, item.hour)
    assertEquals(30, item.minute)
    assertEquals(27, item.act.size)
    assertEquals("缺省铃音", item.act[7])
  }

  @Test
  fun movingCategoryRewritesOnlyBase1() {
    for (raw in AtkSamples.PARAMS) {
      val moved = replaceBaseField(raw, 1, "103")
      val original = AtkItem.parse(1L, raw)
      val result = AtkItem.parse(1L, moved)
      assertEquals(3, result.pageIndex())
      assertEquals(original.enabled, result.enabled)
      assertEquals(original.rule.serialize(), result.rule.serialize())
      assertEquals(original.kind, result.kind)
      assertEquals(original.name, result.name)
      // Every other base field and every action parameter stays byte-identical.
      assertEquals(
        replaceBaseField(raw, 1, original.page.toString()),
        replaceBaseField(moved, 1, original.page.toString()),
      )
    }
  }

  @Test
  fun movePreservesMixedEnabledFlagsFromABackup() {
    val raw = AtkSamples.PARAMS[17]
    val enabled = replaceBaseField(raw, 10, "1")
    assertTrue(AtkItem.parse(1L, enabled).enabled)
    val moved = replaceBaseField(enabled, 1, "102")
    val item = AtkItem.parse(1L, moved)
    assertTrue(item.enabled)
    assertEquals(2, item.pageIndex())
  }

  @Test
  fun newAlarmKeepsTheTabItWasCreatedFrom() {
    for (tab in 0..3) {
      val created = AtkItem.newAlarm(0, tab)
      assertEquals(tab, created.pageIndex())
      val reloaded = AtkItem.parse(9L, created.param())
      assertEquals(tab, reloaded.pageIndex())
      assertEquals("新定时器", reloaded.name)
      assertEquals("ALARM", reloaded.kind)
      // 3.7.3：新建任务带扩展参数 act[27]「暂停时长」、act[28]「静音时长」，共 29 项。
      // 用户明确不要求新版备份能被旧版 AddinTimer 读取；反过来，老数据（AtkSamples.PARAMS /
      // 损坏行）解析后仍是原来的 27 项，一个字段都不会丢，见下列测试。
      assertEquals(29, reloaded.act.size)
      assertEquals("2", reloaded.act[27]) // 默认「3分钟」
      assertEquals("2", reloaded.act[28]) // 默认「3分钟」
    }
  }

  @Test
  fun oldAddinTimerBackupIsStillReadLosslessly() {
    // 用户硬性要求：新版必须 100% 兼容旧版 AddinTimer 数据（不要求反向兼容）。
    // 示例备份里含 FM / SCENE 等非 ALARM 任务，这里用已知的 ALARM 行验证：27 个原有动作参数
    // 一项不多一项不少、param() 逐字节原样写回，扩展字段不污染旧数据。
    val raw = AtkSamples.PARAMS[17] // 早起床（ALARM）
    val item = AtkItem.parse(1L, raw)
    assertEquals("ALARM", item.kind)
    assertEquals(27, item.act.size)
    assertEquals("", item.actValue(28)) // 缺扩展字段，由引擎按默认 3 分钟兜底
    assertEquals(raw, item.param())
  }

  @Test
  fun muteDurationOptionsAndDefault() {
    assertEquals(
      listOf(1, 2, 3, 5, 10, 15, 30),
      AtkOptions.MUTE_DUR.map { it.filter { c -> c.isDigit() }.toInt() },
    )
    assertEquals("3分钟", AtkOptions.MUTE_DUR[AtkItem.intOf(AlarmSpec.DEFAULTS[28])])
  }

  @Test
  fun damagedRowNeverThrows() {
    val item = AtkItem.parse(1L, "")
    assertEquals("ALARM", item.kind)
    assertEquals(27, item.act.size)
    assertTrue(item.summary().isNotEmpty())
  }

  @Test
  fun parameterScreenShowsOriginalRowsPlusPauseAndMuteDuration() {
    val labels = AlarmSpec.FIELDS.map { it.label }
    // 3.7.3：原版 18 行 +「暂停时长」（仅「电源键按下=暂停提醒」时显示）+「静音时长」。
    assertEquals(20, labels.size)
    assertTrue("暂停时长" in labels)
    assertEquals(27, AlarmSpec.FIELDS.first { it.label == "暂停时长" }.index)
    assertTrue("静音时长" in labels)
    assertEquals(28, AlarmSpec.FIELDS.first { it.label == "静音时长" }.index)
    assertTrue("播报位置" !in labels)
    assertTrue("声音模式" !in labels)
    assertTrue("延迟时间" !in labels)
    assertTrue("间隔时间" !in labels)
    assertEquals("播报时间", labels.first())
    assertEquals("提醒备注", labels.last())
  }

  @Test
  fun enabledTaskWithoutFutureIsAutoDisabled() {
    val item = AtkItem.newAlarm(0, 0)
    assertTrue(shouldAutoDisableExpired(item, 0L))
    assertFalse(shouldAutoDisableExpired(item, 1L))
    item.enabled = false
    assertFalse(shouldAutoDisableExpired(item, 0L))
  }

  @Test
  fun firingPathNeverAutoDisablesExpiredOneShot() {
    // 3.7.9 严重缺陷：一次性任务到点触发时 nextMillis 已归零，这正是本次触发的原因。
    // 触发链路的重排程必须禁止落库停用，否则前台服务 / 执行界面读到 disabled 会直接终止。
    val countdown = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET
      rule.hourCycle = 1
      rule.cdMinutes = 1
      nextMs = System.currentTimeMillis() - 60_000L
    }
    assertTrue(countdown.enabled)
    assertTrue(shouldAutoDisableExpired(countdown, 0L))              // 冷排程：允许停用
    assertFalse(shouldAutoDisableExpired(countdown, 0L, false))      // 触发链路：禁止停用

    val once = AtkItem.newAlarm(0, 0).apply { rule.mode = Rule.MODE_ONCE }
    assertFalse(shouldAutoDisableExpired(once, 0L, false))
    assertFalse(shouldAutoDisableExpired(once, 1L, false))
    assertTrue(shouldAutoDisableExpired(once, 0L, true))
  }

  @Test
  fun expiredOneShotNeedsInactiveSaveWarningEvenIfDisabledOrNextMillisMisleading() {
    val now = LocalDateTime.of(2026, 11, 20, 9, 30)
    val once = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_ONCE
      rule.sy = 2026; rule.sm = 11; rule.sd = 11
    }
    // 3.7.7：直接按指定日期判定，不再要求 enabled，也不被 nextMillis 的偶发偏差带偏。
    assertTrue(needsInactiveSaveWarning(once, 1L, now))
    once.enabled = false
    assertTrue(needsInactiveSaveWarning(once, 1L, now))

    val future = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_ONCE
      rule.sy = 2026; rule.sm = 11; rule.sd = 25
    }
    assertFalse(needsInactiveSaveWarning(future, 1L, now))

    val target = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET
      rule.ey = 2026; rule.em = 11; rule.ed = 11
    }
    assertTrue(needsInactiveSaveWarning(target, 1L, now))

    val countdown = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET
      rule.hourCycle = 1
      rule.ey = 2020; rule.em = 1; rule.ed = 1
    }
    assertFalse(needsInactiveSaveWarning(countdown, 1L, now))

    val days = AtkItem.newAlarm(0, 0).apply { rule.mode = Rule.MODE_DAYS }
    assertFalse(needsInactiveSaveWarning(days, 0L, now))
  }

  @Test
  fun inactiveSaveWarningSurvivesInvalidLegacyDates() {
    // 3.8.3：导入的旧版数据可能缺规则字段（指定日期 / 目标日期为 0）。此前
    // needsInactiveSaveWarning 里的 LocalDate.of 没有保护，点「确定」直接抛异常，
    // 本次编辑完全不落库——重启后任务消失。现在必须返回布尔值而不是抛异常。
    val now = LocalDateTime.of(2026, 12, 5, 9, 30)
    val onceAllZero = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_ONCE
      rule.sy = 0; rule.sm = 0; rule.sd = 0
    }
    assertTrue(needsInactiveSaveWarning(onceAllZero, 0L, now))
    assertTrue(needsInactiveSaveWarning(onceAllZero, 1L, now))

    val targetAllZero = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET   // hourCycle=0：目标日期模式
      rule.ey = 0; rule.em = 0; rule.ed = 0
    }
    assertTrue(needsInactiveSaveWarning(targetAllZero, 0L, now))
    assertTrue(needsInactiveSaveWarning(targetAllZero, 1L, now))

    // 月份越界同样不能崩（如手工导入的 13 月）。
    val monthOverflow = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_ONCE
      rule.sy = 2026; rule.sm = 13; rule.sd = 11
    }
    assertTrue(needsInactiveSaveWarning(monthOverflow, 0L, now))
  }

  @Test
  fun yearMonthSummaryShowsConcreteDayInsteadOfOnlyMonth() {
    val item = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_YEAR_MONTH
      rule.months = "7"      // 0-based：8 月
      rule.monthDays = "7"   // 0-based：8 日
    }
    assertEquals("[按月] 8月8日", item.summary())

    // 多个日期也要全部显示，不能退化成只有月份。
    item.rule.monthDays = "7,14"
    assertEquals("[按月] 8月8日,15日", item.summary())

    // 月末选项（索引 30/31）在原版里会落到当月最后一天。
    item.rule.monthDays = "30"
    assertEquals("[按月] 8月月末", item.summary())

    // 指周计算：月份 + 第几个 + 周几。
    item.rule.byWeek = 1
    item.rule.nthWeek = "1"
    item.rule.nthWeekday = "1"
    assertEquals("[按月] 8月第2个周一", item.summary())
  }

  @Test
  fun lunarSummaryUsesFullChineseDayName() {
    val item = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_LUNAR
      rule.lunarMonth = 1
      rule.lunarDay = 1
    }
    assertEquals("[阴历] 正月初一", item.summary())

    item.rule.lunarDay = 10
    assertEquals("[阴历] 正月初十", item.summary())
    item.rule.lunarDay = 15
    assertEquals("[阴历] 正月十五", item.summary())
    item.rule.lunarDay = 21
    assertEquals("[阴历] 正月廿一", item.summary())

    item.rule.lunarMonth = 8
    item.rule.lunarDay = 8
    item.rule.lunarLeap = 1
    assertEquals("[阴历] 闰八月初八", item.summary())
  }

  @Test
  fun lunarDayLabelMatchesEditorOptions() {
    for (d in 1..30) {
      assertEquals(AtkOptions.LUNAR_DAYS[d - 1], cn.nnci.addintimer.Lunar.dayLabel(d))
    }
    assertEquals("最后一天", cn.nnci.addintimer.Lunar.dayLabel(31))
  }

  @Test
  fun countdownSummaryUsesMinutesInsteadOfStaleTargetDate() {
    // 3.8.1：「从现在开始」倒计时靠 cdMinutes + 保存锚点执行，目标日期 ey/em/ed
    // 是导入旧数据里遗留的过期值，绝不能出现在首页第二行或编辑页「当前规则」。
    val fromNow = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET
      rule.hourCycle = 1
      rule.cdMinutes = 3
      rule.ey = 2020; rule.em = 7; rule.ed = 3
    }
    assertEquals("[倒计时] 3分钟后", fromNow.summary())
    assertTrue("倒计时摘要不应残留旧目标日期", !fromNow.summary().contains("2020"))
    assertEquals(
      "倒计时：从现在开始 3 分钟后（一次性）",
      fromNow.rule.describe(),
    )

    // cdMinutes 为 0 时按至少 1 分钟显示，与原版保存逻辑一致。
    fromNow.rule.cdMinutes = 0
    assertEquals("[倒计时] 1分钟后", fromNow.summary())

    // 「否 = 目标日期」才显示目标日期，标签为完整「倒计时」而非「倒计」。
    val targetDate = AtkItem.newAlarm(0, 0).apply {
      rule.mode = Rule.MODE_TARGET
      rule.hourCycle = 0
      rule.ey = 2027; rule.em = 1; rule.ed = 8
    }
    assertEquals("[倒计时] 2027-01-08", targetDate.summary())
    assertTrue(!targetDate.summary().contains("[倒计]"))
    assertEquals("目标日期：2027-01-08（一次性）", targetDate.rule.describe())
  }

  @Test
  fun fgsBootstrapNotificationIdNeverCollidesWithAlarmNotifications() {
    // 3.8.0：占位通知 id 若与闹钟通知 id 相同，真正响铃时的 startForeground 会被当成刷新，
    // 全屏 intent 失效。覆盖正常 id、0、以及足以让 910000+id 逼近占位的极端 id。
    for (id in listOf(0L, 1L, 7L, 100L, 9999L, 10000L, 1_000_000L)) {
      assertTrue("taskId=$id 与占位通知 id 冲突", fgsBootstrapIdNeverCollides(id))
    }
  }
}
