package com.lentikr.reminder.timer

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.8.2：底部标签栏「图标 + 文字」两行必须在最小高度内放得下。
 * 之前 Row 被写死 56.dp，emoji 行高膨胀后第二行文字落到系统导航栏下面，
 * 实机表现为「常用 / 生活 / 纪念日 / 生日」下半截显示不全。
 */
class AtkTabBarLayoutTest {

  @Test
  fun twoLinesFitInsideTheMinimumHeight() {
    assertTrue(
      "两行内容高度 ${AtkTabBarSpec.contentHeightDp}dp 必须小于可用高度 ${AtkTabBarSpec.usableHeightDp}dp，否则文字会被挤出标签栏",
      AtkTabBarSpec.contentHeightDp < AtkTabBarSpec.usableHeightDp,
    )
  }

  @Test
  fun explicitLineHeightsLeaveRoomForGlyphDescent() {
    // 图标/文字分别是 18.sp / 13.sp；行高必须比字号大，避免单行 ellipsis 裁掉汉字下缘。
    assertTrue(AtkTabBarSpec.IconLineHeightSp > 18)
    assertTrue(AtkTabBarSpec.LabelLineHeightSp > 13)
    assertTrue(AtkTabBarSpec.GapDp > 0)
  }
}
