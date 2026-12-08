package org.cabetus

import org.cabetus.data.classweb.ClassMobileAttendanceDomExtractor
import org.cabetus.data.classweb.ClassMobileAttendanceDomExtractor.ErrorCode
import org.cabetus.data.classweb.ClassMobileAttendanceEntryDom
import org.cabetus.data.classweb.MobileAttendanceReadFlow
import org.cabetus.data.classweb.MobileAttendanceReadFlow.Entry
import org.cabetus.data.classweb.MobileAttendanceReadFlow.LoadingGate
import org.cabetus.data.classweb.MobileAttendanceReadFlow.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassMobileAttendanceEntryDomTest {
    @Test fun navigationUsesOnlyVerifiedEntryAndMobileMenu() {
        val script = ClassMobileAttendanceEntryDom.SCRIPT
        assertTrue(script.contains("モバイル出席登録"))
        assertTrue(script.contains("スマートフォンENTER"))
        assertTrue(script.contains("location.hostname!=='class.admin.tus.ac.jp'"))
        assertTrue(script.contains("links.length!==1"))
        assertFalse(script.contains("学生出欠状況確認"))
        assertFalse(script.contains(".submit("))
        assertFalse(script.contains("input"))
        assertFalse(script.contains(".value"))
    }

    // ---- 入口スクリプトの構造（実機の Pky50102 共有・折りたたみメニュー） ----

    @Test fun entryAcceptsAnyUprxPathAndFallsBackToAnyClickable() {
        val script = ClassMobileAttendanceEntryDom.SCRIPT
        // JSF の forward でパスが変わっても同じ手順で探す（Bsa50101/Pky50102 に限定しない）。
        assertTrue(script.contains("location.pathname.indexOf('/uprx/')!==0"))
        assertFalse(script.contains("Bsa50101"))
        assertFalse(script.contains("Pky50102"))
        // 実機で確認済みの class を優先し、無ければ一般的なクリック要素へフォールバックする。
        assertTrue(script.contains("a.ui-link.ui-btn.ui-icon-carat-r"))
        assertTrue(script.contains("a, button, [role=\"button\"]"))
        // 折りたたみメニューの中だけにリンクがある場合は、開閉要素を押して 'opening' を返す。
        assertTrue(script.contains("getElementById('menuPanel')"))
        assertTrue(script.contains("a[href=\"#menuPanel\"], button[aria-controls=\"menuPanel\"], a.ui-btn.ui-icon-bars"))
        assertTrue(script.contains("return 'opening'"))
        // トップページの ENTER は pathname 一致で判定する。
        assertTrue(script.contains("e.pathname==='/uprx/MobileShibbolethAuthServlet'"))
    }

    @Test fun entryValuesAreParsedFromQuotedJavascriptResults() {
        assertEquals(Entry.ENTER, Entry.fromValue("\"enter\""))
        assertEquals(Entry.OPENED, Entry.fromValue("\"opened\""))
        assertEquals(Entry.OPENING, Entry.fromValue("\"opening\""))
        assertEquals(Entry.WAITING, Entry.fromValue("\"waiting\""))
        assertEquals(Entry.ENTER, Entry.fromValue("enter"))
        assertEquals(Entry.UNKNOWN, Entry.fromValue(null))
        assertEquals(Entry.UNKNOWN, Entry.fromValue("\"\""))
        assertEquals(Entry.UNKNOWN, Entry.fromValue("null"))
        assertEquals(Entry.UNKNOWN, Entry.fromValue("\"garbage\""))
    }

    // ---- 読み込み停滞（onPageFinished が来ない） ----

    @Test fun loadingStallUsesReadyStateOnlyAfterTheThreshold() {
        // まだ閾値未満は従来どおり待つ。
        assertEquals(LoadingGate.WAIT, MobileAttendanceReadFlow.loadingGate(true, 0L, "complete", true))
        assertEquals(LoadingGate.WAIT, MobileAttendanceReadFlow.loadingGate(true, 2_499L, "complete", true))
        // 閾値以上で DOM が読めるなら進む（遅い外部リソースで固まらない）。
        assertEquals(LoadingGate.COMPLETE, MobileAttendanceReadFlow.loadingGate(true, 2_500L, "\"complete\"", true))
        assertEquals(LoadingGate.BYPASS, MobileAttendanceReadFlow.loadingGate(true, 2_500L, "interactive", true))
        // まだ読み込み中・判定不能は待つ。
        assertEquals(LoadingGate.WAIT, MobileAttendanceReadFlow.loadingGate(true, 9_000L, "loading", true))
        assertEquals(LoadingGate.WAIT, MobileAttendanceReadFlow.loadingGate(true, 9_000L, null, true))
        // 時間割モードは従来どおり待つ（読み込み中に DOM を取り込まない）。
        assertEquals(LoadingGate.WAIT, MobileAttendanceReadFlow.loadingGate(true, 9_000L, "complete", false))
        // そもそも読み込み中でなければ待たない。
        assertEquals(LoadingGate.BYPASS, MobileAttendanceReadFlow.loadingGate(false, 9_000L, "loading", true))
    }

    @Test fun readyStateNormalization() {
        assertEquals("complete", MobileAttendanceReadFlow.normalizeReadyState("\"complete\""))
        assertEquals("interactive", MobileAttendanceReadFlow.normalizeReadyState(" interactive "))
        assertNull(MobileAttendanceReadFlow.normalizeReadyState("null"))
        assertNull(MobileAttendanceReadFlow.normalizeReadyState(""))
        assertNull(MobileAttendanceReadFlow.normalizeReadyState(null))
    }

    // ---- Pky50102 の「メニューと出席ページが同じ URL」問題 ----

    @Test fun menuOnTheMobilePathStillClicksTheEntryLink() {
        // 同じ Pky50102 でも、VERIFY が通らない間は入口リンクを押す段階を先に進める。
        assertEquals(
            Step.WaitNavigation,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.TITLE_NOT_FOUND,
                onMobilePage = true,
                entry = Entry.OPENED,
                noCoursesSettled = false,
                notReadySettled = false,
            ),
        )
        assertEquals(
            Step.WaitNavigation,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.NO_COURSES,
                onMobilePage = true,
                entry = Entry.ENTER,
                noCoursesSettled = false,
                notReadySettled = false,
            ),
        )
        // 折りたたみメニューを開いただけなら、リンクが現れるのを待つ。
        assertEquals(
            Step.WaitToggle,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.TITLE_NOT_FOUND,
                onMobilePage = true,
                entry = Entry.OPENING,
                noCoursesSettled = false,
                notReadySettled = false,
            ),
        )
    }

    @Test fun verifiedPageIsCapturedImmediately() {
        assertEquals(
            Step.Capture,
            MobileAttendanceReadFlow.decideStep(
                verified = true,
                verification = null,
                onMobilePage = true,
                entry = Entry.UNKNOWN,
                noCoursesSettled = false,
                notReadySettled = false,
            ),
        )
    }

    @Test fun noCoursesSettlesOnlyAfterTheStableWindow() {
        val early = MobileAttendanceReadFlow.decideStep(
            verified = false,
            verification = ErrorCode.NO_COURSES,
            onMobilePage = true,
            entry = Entry.WAITING,
            noCoursesSettled = false,
            notReadySettled = true,
        )
        assertEquals(Step.KeepWaiting, early)
        val settled = MobileAttendanceReadFlow.decideStep(
            verified = false,
            verification = ErrorCode.NO_COURSES,
            onMobilePage = true,
            entry = Entry.WAITING,
            noCoursesSettled = true,
            notReadySettled = true,
        )
        assertEquals(Step.SettleNoCourses, settled)
        // 出席ページ以外の NO_COURSES は「受付対象なし」と確定しない（メニューを押す）。
        assertEquals(
            Step.KeepWaiting,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.NO_COURSES,
                onMobilePage = false,
                entry = Entry.WAITING,
                noCoursesSettled = true,
                notReadySettled = true,
            ),
        )
    }

    @Test fun unreadablePageSettlesWithItsReasonOnlyOnTheMobilePage() {
        val onPage = MobileAttendanceReadFlow.decideStep(
            verified = false,
            verification = ErrorCode.INVALID_RESULT,
            onMobilePage = true,
            entry = Entry.UNKNOWN,
            noCoursesSettled = false,
            notReadySettled = true,
        )
        assertEquals(Step.Fail(ErrorCode.INVALID_RESULT), onPage)
        assertEquals(ErrorCode.INVALID_RESULT.userMessage, (onPage as Step.Fail).reason?.userMessage)
        // 別画面でのパース不能は待つ（誤って失敗を確定しない）。
        assertEquals(
            Step.KeepWaiting,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.SCRIPT_FAILED,
                onMobilePage = false,
                entry = Entry.WAITING,
                noCoursesSettled = false,
                notReadySettled = true,
            ),
        )
    }

    @Test fun mobilePageWithoutEntryLinkSettlesOnlyAfterTheStableWindow() {
        val verification = ErrorCode.TITLE_NOT_FOUND
        assertEquals(
            Step.KeepWaiting,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = verification,
                onMobilePage = true,
                entry = Entry.WAITING,
                noCoursesSettled = false,
                notReadySettled = false,
            ),
        )
        assertEquals(
            Step.Fail(verification),
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = verification,
                onMobilePage = true,
                entry = Entry.WAITING,
                noCoursesSettled = false,
                notReadySettled = true,
            ),
        )
    }

    @Test fun pressedEntryKeepsWaitingInsteadOfFailingDuringTransition() {
        // 入口リンクを押した document では、JSF の反映が遅くても 4 秒で失敗にしない。
        assertEquals(
            Step.KeepWaiting,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.TITLE_NOT_FOUND,
                onMobilePage = true,
                entry = Entry.WAITING,
                noCoursesSettled = true,
                notReadySettled = true,
                entryAlreadyPressed = true,
            ),
        )
        // 押していない document では従来どおり確定する。
        assertEquals(
            Step.Fail(ErrorCode.TITLE_NOT_FOUND),
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.TITLE_NOT_FOUND,
                onMobilePage = true,
                entry = Entry.WAITING,
                noCoursesSettled = false,
                notReadySettled = true,
            ),
        )
    }

    @Test fun nonMobilePageKeepsWaitingForNavigation() {
        assertEquals(
            Step.KeepWaiting,
            MobileAttendanceReadFlow.decideStep(
                verified = false,
                verification = ErrorCode.MAIN_CONTENT_NOT_FOUND,
                onMobilePage = false,
                entry = Entry.UNKNOWN,
                noCoursesSettled = true,
                notReadySettled = true,
            ),
        )
    }

    @Test fun errorUserMessageIsAlwaysAvailable() {
        // 失敗確定時は必ず日本語の理由が出る（空メッセージで無言タイムアウトしない）。
        ErrorCode.entries.forEach { code ->
            assertTrue(code.name, code.userMessage.isNotBlank())
        }
        assertFalse(ClassMobileAttendanceDomExtractor.KNOWN_PATHS.isEmpty())
    }
}
