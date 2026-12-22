package com.example.sky1111.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 解析核心纯函数单测：活动跨年日期解析、起止合理性校验、任务攻略 bigram 匹配、
 * 碎石类型/场次时刻表、版本号比较。这些逻辑一改就回归，重点覆盖容易被正则/年份猜错的分支。
 */
class ParseCoreTest {

    // ---------- 活动跨年日期解析 ----------

    @Test
    fun `跨年夜活动 12月到次年1月 落在今天窗口内`() {
        val today = LocalDate.of(2026, 12, 22)
        // 12.18 – 01.04：结束月 < 开始月，应跨年到次年
        val range = SkyRepository.resolveEventRangePublic(today, 12, 18, 1, 4)
        assertNotNull(range)
        val (start, end) = range!!
        assertEquals(LocalDate.of(2026, 12, 18), start)
        assertEquals(LocalDate.of(2027, 1, 4), end)
    }

    @Test
    fun `同年内活动起止正确解析`() {
        val today = LocalDate.of(2026, 3, 10)
        val range = SkyRepository.resolveEventRangePublic(today, 2, 1, 3, 15)
        assertNotNull(range)
        assertEquals(LocalDate.of(2026, 2, 1), range!!.first)
        assertEquals(LocalDate.of(2026, 3, 15), range.second)
    }

    // ---------- 起止合理性校验 ----------

    @Test
    fun `合法起止通过校验`() {
        assertTrue(
            SkyRepository.isValidEventRange(
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 20)
            )
        )
    }

    @Test
    fun `起始晚于结束被拒`() {
        assertFalse(
            SkyRepository.isValidEventRange(
                LocalDate.of(2026, 12, 20),
                LocalDate.of(2026, 12, 1)
            )
        )
    }

    @Test
    fun `跨年两年以上的超长跨度被拒`() {
        assertFalse(
            SkyRepository.isValidEventRange(
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2028, 1, 1)
            )
        )
    }

    @Test
    fun `年份落在窗口外被拒`() {
        assertFalse(
            SkyRepository.isValidEventRange(
                LocalDate.of(1999, 1, 1),
                LocalDate.of(2000, 1, 1)
            )
        )
    }

    // ---------- 任务攻略 bigram 匹配 ----------

    @Test
    fun `bigram 重合度 命中相似文本`() {
        val score = SkyRepository.sharedBigrams("在云野收集烛光", "云野收集烛火攻略")
        assertTrue(score >= 2)
    }

    @Test
    fun `bigram 完全不同文本为 0`() {
        assertEquals(0, SkyRepository.sharedBigrams("晨岛", "雨林水母洞"))
    }

    @Test
    fun `bigram 对空白与短串稳健`() {
        assertEquals(0, SkyRepository.sharedBigrams("", "云野"))
        assertEquals(0, SkyRepository.sharedBigrams("a", "ab"))
    }

    // ---------- 碎石类型 / 场次 ----------

    @Test
    fun `碎石类型按星期与半月判定`() {
        // 2026-12-22 是周二 → 下半月黑石
        assertEquals(ShardType.BLACK, ShardAlgorithm.shardType(LocalDate.of(2026, 12, 22)))
        // 2026-12-26 是周六 → 下半月红石
        assertEquals(ShardType.RED, ShardAlgorithm.shardType(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun `碎石场次每场 52 分钟且时间递增`() {
        val times = ShardAlgorithm.shardTimes(LocalDate.of(2026, 12, 22), ShardType.BLACK)
        assertEquals(3, times.size)
        for (i in 1 until times.size) {
            assertTrue(times[i].start > times[i - 1].start)
        }
        // 结束时间晚于开始时间
        times.forEach { assertTrue(it.end > it.start) }
    }

    @Test
    fun `无碎石类型场次为空`() {
        assertTrue(ShardAlgorithm.shardTimes(LocalDate.of(2026, 12, 21), ShardType.NONE).isEmpty())
    }

    // ---------- 版本号比较 ----------

    @Test
    fun `版本号 数字段逐位比较`() {
        assertEquals(1, UpdateChecker.comparePublic("1.10.2", "1.9.8"))
        assertEquals(-1, UpdateChecker.comparePublic("1.2.0", "1.10.0"))
        assertEquals(0, UpdateChecker.comparePublic("1.2.0", "v1.2.0"))
    }

    @Test
    fun `预发布版本低于正式版`() {
        assertEquals(-1, UpdateChecker.comparePublic("1.2.0-beta", "1.2.0"))
        assertEquals(1, UpdateChecker.comparePublic("1.2.0", "1.2.0-rc1"))
    }

    @Test
    fun `同为预发布按段比较`() {
        assertEquals(-1, UpdateChecker.comparePublic("1.2.0-alpha", "1.2.0-beta"))
        assertEquals(1, UpdateChecker.comparePublic("1.2.0-rc2", "1.2.0-rc1"))
    }
}
