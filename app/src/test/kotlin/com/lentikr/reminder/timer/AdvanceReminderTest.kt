package com.lentikr.reminder.timer

import cn.nnci.addintimer.Lunar
import cn.nnci.addintimer.Occurrence
import cn.nnci.addintimer.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** 3.8.4：生日 / 纪念日「提前 N 天提醒」的规则往返、触发日与过期判断。 */
class AdvanceReminderTest {

  @Test
  fun old28FieldRuleParsesAsNoAdvanceAndSerializesBackTo28Fields() {
    val old = "3#1,2,3,4,5#2026#11#9#1#2026#11#9##7#0#7#0#0#1#1#0#2026#11#9#30#0##0#60#23#59"
    val r = Rule.parse(old)
    assertEquals(0, r.advanceDays)
    assertEquals(0, r.effectiveAdvanceDays())
    assertEquals(old, r.serialize())
    assertEquals(28, r.serialize().split("#").size)
  }

  @Test
  fun advanceDaysRoundTripsAs29thFieldAndClampsTo60() {
    val r = Rule().apply {
      mode = Rule.MODE_LUNAR
      lunarMonth = 8; lunarDay = 15
      advanceDays = 3
    }
    val back = Rule.parse(r.serialize())
    assertEquals(3, back.advanceDays)
    assertEquals(29, r.serialize().split("#").size)

    assertEquals(60, Rule.parse(r.serialize().replace(Regex("#3$"), "#999")).advanceDays)
    assertEquals(0, Rule.parse(r.serialize().replace(Regex("#3$"), "#-5")).advanceDays)
  }

  @Test
  fun lunarBirthdayFiresOnAdvanceDayAndBirthdayAcrossMonthBoundary() {
    val birthday = Lunar.toSolar(2026, 8, 15, false)
    val r = Rule().apply {
      mode = Rule.MODE_LUNAR
      lunarMonth = 8; lunarDay = 15
      advanceDays = 3
    }
    val fireDay = birthday.minusDays(3)
    assertTrue(Occurrence.matches(r, fireDay))
    assertTrue(Occurrence.matches(r, birthday))
    assertFalse(Occurrence.matches(r, birthday.minusDays(1)))
    assertFalse(Occurrence.matches(r, birthday.minusDays(2)))
    assertEquals(
      listOf(fireDay.atTime(8, 0), birthday.atTime(8, 0)),
      Occurrence.next(r, 8, 0, birthday.minusDays(20).atStartOfDay(), 2),
    )
  }

  @Test
  fun yearMonthBirthdayWithAdvanceOneDay() {
    val r = Rule().apply {
      mode = Rule.MODE_YEAR_MONTH
      months = "7"      // 8 月
      monthDays = "7"   // 8 日
      byWeek = 0
      advanceDays = 1
    }
    assertTrue(Occurrence.matches(r, java.time.LocalDate.of(2027, 8, 7)))
    assertTrue(Occurrence.matches(r, java.time.LocalDate.of(2027, 8, 8)))
    assertEquals(
      listOf(LocalDateTime.of(2027, 8, 7, 9, 0), LocalDateTime.of(2027, 8, 8, 9, 0)),
      Occurrence.next(r, 9, 0, LocalDateTime.of(2027, 8, 1, 0, 0), 2),
    )
    val item = AtkItem.newAlarm(0, 3).apply { this.rule = r }
    assertTrue(item.summary().contains("提前1天"))
  }

  @Test
  fun onceDateWithAdvanceDaysFiresTwiceAndExpiresByTargetDate() {
    val r = Rule().apply {
      mode = Rule.MODE_ONCE
      sy = 2026; sm = 12; sd = 11
      advanceDays = 3
    }
    val item = AtkItem.newAlarm(0, 0).apply {
      name = "12.11 纪念日"
      hour = 9; minute = 30
      this.rule = r
    }
    assertEquals(
      listOf(LocalDateTime.of(2026, 12, 8, 9, 30), LocalDateTime.of(2026, 12, 11, 9, 30)),
      Occurrence.next(r, 9, 30, LocalDateTime.of(2026, 12, 1, 0, 0), 3),
    )
    assertTrue(item.summary().contains("提前3天"))
    assertTrue(r.describe().contains("提前 3 天与当天各提醒"))

    val next = 1_800_000_000_000L
    assertFalse(needsInactiveSaveWarning(item, next, LocalDateTime.of(2026, 12, 7, 20, 0)))
    assertFalse(needsInactiveSaveWarning(item, next, LocalDateTime.of(2026, 12, 9, 20, 0)))
    assertTrue(needsInactiveSaveWarning(item, next, LocalDateTime.of(2026, 12, 12, 20, 0)))
  }

  @Test
  fun otherModesIgnoreAdvanceDays() {
    val r = Rule().apply {
      mode = Rule.MODE_WEEK
      weekdays = "1,2,3,4,5"
      advanceDays = 3
    }
    assertEquals(0, r.effectiveAdvanceDays())
    assertEquals(28, r.serialize().split("#").size)
    assertFalse(Occurrence.matches(r, java.time.LocalDate.of(2026, 12, 5)))
    assertTrue(Occurrence.matches(r, java.time.LocalDate.of(2026, 12, 4)))
  }
}
