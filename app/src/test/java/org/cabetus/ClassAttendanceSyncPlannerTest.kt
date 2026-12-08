package org.cabetus

import org.cabetus.data.classweb.*
import org.cabetus.data.local.*
import org.cabetus.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ClassAttendanceSyncPlannerTest {
    private fun preview(date: String="09/28", day: String="月1", mark: String="〇", period: Int?=1) =
        ClassAttendanceImportPreview("化学",listOf(ClassAttendancePreviewRow(2,date,null,day,period,mark,AttendanceResolver.fromMark(mark))),emptyList(),emptyList())
    @Test fun savesVerifiedAcademicYearAndBlank() {
        val row = ClassAttendanceSyncPlanner.plan(preview(mark="　"),2026,"後期","994347W",123).single()
        assertEquals("",row.rawMark)
        assertEquals(123L,row.fetchedAt)
        assertEquals(LocalDate.of(2026,9,28).atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli(),row.date)
    }
    @Test fun resolvesJanuaryToNextYear() {
        val row=ClassAttendanceSyncPlanner.plan(preview("01/11"),2026,"後期","994347W",123).single()
        assertEquals(LocalDate.of(2027,1,11).atStartOfDay(ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli(),row.date)
    }
    @Test fun rejectsUnverifiedAndAmbiguous() {
        for(p in listOf(preview(day="火1"),preview(period=null),preview(mark="?"),preview().copy(provisional=true))) {
            assertTrue(runCatching{ClassAttendanceSyncPlanner.plan(p,2026,"後期","994347W",1)}.isFailure)
        }
    }
    @Test fun rejectsConflictingDuplicate() {
        val p=preview();val conflict=p.copy(rows=p.rows+preview(mark="×").rows)
        assertTrue(runCatching{ClassAttendanceSyncPlanner.plan(conflict,2026,"後期","994347W",1)}.isFailure)
    }
    @Test fun classProjectionDoesNotMutatePdfOrDuplicateAndFiltersYear() {
        val row=ClassAttendanceSyncPlanner.plan(preview(),2026,"後期","994347W",1).single()
        val pdf=ClassSessionEntity(courseCode=row.courseCode,sessionNo=2,date=row.date,period=1,mark="×")
        assertEquals("〇",EffectiveClassSessions.project(listOf(pdf),listOf(row),2026).single().mark)
        assertEquals("×",pdf.mark)
        assertEquals(listOf(pdf),EffectiveClassSessions.project(listOf(pdf),listOf(row),2025))
        assertEquals(AttendanceStatus.ABSENT,AttendanceResolver.resolve("〇",false,AttendanceStatus.ABSENT).status)
    }
    @Test fun syncScriptHasContextAndExactCodeGuard() {
        assertTrue(ClassAttendanceSyncDom.SCRIPT.contains("div.ui-outputpanel"))
    }
    @Test fun rosterCodeMustBeUnique() {
        assertEquals("994347W",ClassAttendanceSyncDom.courseCode("月1 化学 教員 994347W 出席率100％"))
        assertNull(ClassAttendanceSyncDom.courseCode("994347W 9943439"))
    }
    @Test fun rosterCodeNormalizesFullWidthDigitsAndSpaces() {
        assertEquals("994347W",ClassAttendanceSyncDom.courseCode("９９４３４７Ｗ 化学"))
        assertEquals("994347W",ClassAttendanceSyncDom.courseCode("　月1　化学　994347W　"))
        assertNull(ClassAttendanceSyncDom.courseCode(""))
    }

    @Test fun parseResultReportsSpecificJapaneseReasons() {
        val success = ClassAttendanceSyncDom.parseResult(
            """{"ok":true,"context":{"year":2026,"term":"後期","selectedText":"2026年度 後期"},
               "codes":["994347W"]}""",
        )
        assertTrue(success.isSuccess)
        assertEquals(2026, success.context!!.year)
        assertEquals("後期", success.context!!.term)
        assertEquals(listOf("994347W"), success.context!!.codes)

        // 失敗は「1 つの曖昧な文字列」に丸めず、原因ごとの日本語理由を返す。
        val ambiguous = ClassAttendanceSyncDom.parseResult(
            """{"ok":false,"error":"MAIN_CONTENT_AMBIGUOUS"}""",
        )
        assertNull(ambiguous.context)
        assertEquals("MAIN_CONTENT_AMBIGUOUS", ambiguous.errorCode)
        assertTrue(ambiguous.message.contains(".mainContent"))

        val missing = ClassAttendanceSyncDom.parseResult(
            """{"ok":false,"error":"ACADEMIC_CONTEXT_NOT_FOUND"}""",
        )
        assertTrue(missing.message.contains("年度・学期"))
        assertFalse(missing.isPaginationActive)

        val invalid = ClassAttendanceSyncDom.parseResult("not json")
        assertEquals(ClassAttendanceSyncDom.ErrorCode.INVALID_RESULT.jsCode, invalid.errorCode)
        assertTrue(invalid.message.isNotBlank())
        assertEquals(null, ClassAttendanceSyncDom.parse(null))
        assertNull(ClassAttendanceSyncDom.parse("""{"ok":false,"error":"PAGE_NOT_VISIBLE"}"""))
    }

    @Test fun paginationActiveKeepsResolvedContextForMultiPageTraversal() {
        val result = ClassAttendanceSyncDom.parseResult(
            """{"ok":false,"error":"PAGINATION_ACTIVE",
               "context":{"year":2026,"term":"前期","selectedText":"2026年度 前期"},
               "codes":["994347W"]}""",
        )
        assertNull(result.context)
        assertTrue(result.isPaginationActive)
        assertEquals(2026, result.paginationContext!!.year)
        assertEquals("前期", result.paginationContext!!.term)
        assertEquals(listOf("994347W"), result.paginationContext!!.codes)
        assertTrue(result.message.contains("ページ送り"))
    }

    @Test fun singlePagePaginatorIsAlreadyShowingAllRows() {
        // next/prev 無効・ページ 1 件・「1/1」は全件表示済みとして許可する。
        assertFalse(ClassAttendanceSyncDom.evaluatePaginator(false, false, 1, "1/1"))
        assertFalse(ClassAttendanceSyncDom.evaluatePaginator(false, false, 1, "1-13/13"))
        assertFalse(ClassAttendanceSyncDom.evaluatePaginator(false, false, 0, null))
        assertFalse(ClassAttendanceSyncDom.evaluatePaginator(false, false, 1, "13件中 1-13件"))
        // 次ページが実在するときだけ「ページ送り中」と判定する。
        assertTrue(ClassAttendanceSyncDom.evaluatePaginator(true, false, 1, "1/2"))
        assertTrue(ClassAttendanceSyncDom.evaluatePaginator(false, false, 3, "1/3"))
        assertTrue(ClassAttendanceSyncDom.evaluatePaginator(false, false, 1, "1-10/25"))
        assertTrue(ClassAttendanceSyncDom.evaluatePaginator(false, false, 1, "25件中 1-10件"))
    }

    @Test fun expandAndNextPageScriptsAreReadOnlyAndHostBound() {
        val expand = ClassAttendanceSyncDom.EXPAND_ALL_SCRIPT
        assertTrue(expand.contains("class.admin.tus.ac.jp"))
        // 「全件表示」の切り替えだけを行い、出欠登録の送信はしない。
        assertFalse(expand.contains(".submit("))
        assertFalse(expand.contains("addJavascriptInterface"))
        assertFalse(expand.contains("document.cookie"))
        assertFalse(expand.contains("localStorage"))
        assertTrue(expand.contains("全件表示"))
        assertTrue(expand.contains("dispatchEvent"))

        val next = ClassAttendanceSyncDom.NEXT_PAGE_SCRIPT
        assertTrue(next.contains("ui-paginator-next"))
        assertFalse(next.contains(".submit("))
        assertFalse(next.contains("document.cookie"))

        assertEquals(ClassAttendanceSyncDom.Action.CLICKED, ClassAttendanceSyncDom.parseAction("\"clicked\""))
        assertEquals(ClassAttendanceSyncDom.Action.SELECTED, ClassAttendanceSyncDom.parseAction("selected"))
        assertEquals(ClassAttendanceSyncDom.Action.NONE, ClassAttendanceSyncDom.parseAction("none"))
        assertEquals(ClassAttendanceSyncDom.Action.NONE, ClassAttendanceSyncDom.parseAction("null"))
        assertEquals(ClassAttendanceSyncDom.Action.UNEXPECTED_PAGE, ClassAttendanceSyncDom.parseAction("\"UNEXPECTED_PAGE\""))
        assertEquals(ClassAttendanceSyncDom.Action.UNKNOWN, ClassAttendanceSyncDom.parseAction("garbage"))
    }
}
