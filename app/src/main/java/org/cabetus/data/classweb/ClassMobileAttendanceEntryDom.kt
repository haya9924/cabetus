package org.cabetus.data.classweb

/**
 * CLASS スマートフォン入口と「モバイル出席登録」メニューだけを操作する固定スクリプト。
 *
 * 実機では **入口メニューとモバイル出席登録ページが同じ `/uprx/up/pk/pky501/Pky50102.xhtml`
 * を共有する** ため、URL パスだけでは「まだメニューか」を判別できない。
 * そのため、このスクリプトはパスを広めに受け（`/uprx/` 配下すべて）、
 * 「モバイル出席登録」の可視リンクが見つかったときだけ押す。
 *
 * - トップページ: `スマートフォンENTER`（可視・完全一致）だけを押す。
 * - `/uprx/` 配下: まず実機で確認済みの `a.ui-link.ui-btn.ui-icon-carat-r` を探し、
 *   無ければ可視の `a` / `button` / `[role="button"]` へフォールバックする。
 * - 折りたたみメニュー（`#menuPanel`）の中にだけリンクがある場合は、
 *   可視のメニュー開閉要素を 1 回だけ押して `opening` を返す（次のポーリングでリンクを押す）。
 *
 * 戻り値は `'enter'` / `'opened'` / `'opening'` / `'waiting'` のいずれか。
 * 出席登録・送信・コード入力は行わない（読取専用）。
 */
object ClassMobileAttendanceEntryDom {

    val SCRIPT: String = """
      (function(){
        if(location.protocol!=='https:'||location.hostname!=='class.admin.tus.ac.jp'||
          (location.port&&location.port!=='443'))return 'waiting';

        function norm(text){
          return String(text==null?'':text).replace(/\s+/g,'');
        }
        function shown(element){
          if(!element||!element.getClientRects)return false;
          if(element.getClientRects().length===0)return false;
          var style=window.getComputedStyle?window.getComputedStyle(element):null;
          if(style&&(style.display==='none'||style.visibility==='hidden'))return false;
          return true;
        }

        // 1) スマートフォン入口（トップページのみ）。
        if(location.pathname==='/'){
          var enter=Array.prototype.filter.call(document.querySelectorAll('a'),function(e){
            return shown(e)&&norm(e.textContent)==='スマートフォンENTER'&&
              e.pathname==='/uprx/MobileShibbolethAuthServlet';
          });
          if(enter.length!==1)return 'waiting';
          enter[0].click();
          return 'enter';
        }

        // 2) CLASS のページ（JSF の forward でパスが変わっても同じ手順で探す）。
        if(location.pathname.indexOf('/uprx/')!==0)return 'waiting';

        var links=Array.prototype.filter.call(
          document.querySelectorAll('a.ui-link.ui-btn.ui-icon-carat-r'),function(e){
            return shown(e)&&norm(e.textContent)==='モバイル出席登録';
          });
        if(links.length===0){
          links=Array.prototype.filter.call(
            document.querySelectorAll('a, button, [role="button"]'),function(e){
              return shown(e)&&norm(e.textContent)==='モバイル出席登録';
            });
        }
        if(links.length!==1){
          // 0 件のときだけ、折りたたみメニューの中のリンクを開く準備をする。
          if(links.length===0){
            var panel=document.getElementById('menuPanel');
            if(panel){
              var hiddenMatch=Array.prototype.some.call(panel.querySelectorAll('a'),function(e){
                return norm(e.textContent)==='モバイル出席登録';
              });
              if(hiddenMatch){
                var toggles=Array.prototype.filter.call(
                  document.querySelectorAll(
                    'a[href="#menuPanel"], button[aria-controls="menuPanel"], a.ui-btn.ui-icon-bars'),
                  function(e){ return shown(e); });
                if(toggles.length===1){
                  toggles[0].click();
                  return 'opening';
                }
              }
            }
          }
          return 'waiting';
        }
        links[0].click();
        return 'opened';
      })();
    """.trimIndent()
}

/**
 * モバイル出席読み取りの純粋な判定。
 *
 * WebView / Android に依存しないため JVM でテストできる。時刻・世代の管理は呼び出し側が行い、
 * ここでは「今どの段階か」だけを決める。
 */
internal object MobileAttendanceReadFlow {

    /** 読み込み完了通知が来ないときに readyState を見始めるまでの時間。 */
    const val LOADING_STALL_MS: Long = 2_500L

    /** 同じ段階のログを繰り返さない間隔。 */
    const val STAGE_LOG_INTERVAL_MS: Long = 5_000L

    /** メニュー開閉を押した直後、リンクが現れるまで再クリックしない時間。 */
    const val TOGGLE_RETRY_MS: Long = 3_000L

    /** `onPageFinished` が来ない場合の読み込みゲート。 */
    enum class LoadingGate {
        /** まだ読み込み中として待つ。 */
        WAIT,

        /** 待たずに DOM を読み進める（読み込み中フラグは維持）。 */
        BYPASS,

        /** 読み込み完了。フラグを下ろして DOM を読み進める。 */
        COMPLETE,
    }

    /**
     * `loading` が続いているときに `if (loading) continue` で止め続けるか判定する。
     *
     * 遅い外部リソース（チャット等）で `onPageFinished` が来ない場合でも、
     * `document.readyState` が `interactive` / `complete` なら DOM は読めるため進める。
     * 時間割モードは従来どおり待つ（[allowStallBypass] = false）。
     */
    fun loadingGate(
        loading: Boolean,
        loadingForMs: Long,
        readyState: String?,
        allowStallBypass: Boolean,
        thresholdMs: Long = LOADING_STALL_MS,
    ): LoadingGate {
        if (!loading) return LoadingGate.BYPASS
        if (!allowStallBypass) return LoadingGate.WAIT
        if (loadingForMs < thresholdMs) return LoadingGate.WAIT
        return when (normalizeReadyState(readyState)) {
            "complete" -> LoadingGate.COMPLETE
            "interactive" -> LoadingGate.BYPASS
            else -> LoadingGate.WAIT
        }
    }

    /** `evaluateJavascript` の戻り値（`"complete"` など）を正規化する。 */
    fun normalizeReadyState(raw: String?): String? {
        val text = raw?.trim()?.trim('"')?.trim()?.lowercase() ?: return null
        return text.takeIf { it.isNotEmpty() && it != "null" }
    }

    /** 入口スクリプトの戻り値。 */
    enum class Entry(val jsValue: String) {
        /** スマートフォンENTER を押した。 */
        ENTER("enter"),

        /** モバイル出席登録リンクを押した。 */
        OPENED("opened"),

        /** 折りたたみメニューを開いた（次のポーリングでリンクを押す）。 */
        OPENING("opening"),

        /** 押せるリンクが無い。 */
        WAITING("waiting"),

        /** 想定外・取得失敗。 */
        UNKNOWN("unknown"),
        ;

        companion object {
            fun fromValue(raw: String?): Entry {
                val text = raw?.trim()?.trim('"')?.trim() ?: return UNKNOWN
                return entries.firstOrNull { it.jsValue == text } ?: UNKNOWN
            }
        }
    }

    /** モバイル出席の 1 ステップで行うこと。 */
    sealed interface Step {
        /** 検証済みページ。読み取る。 */
        data object Capture : Step

        /** 入口リンクを押した。画面遷移を待つ。 */
        data object WaitNavigation : Step

        /** メニューを開いた。リンクが現れるのを待つ。 */
        data object WaitToggle : Step

        /** 「受付対象なし」が安定して確認できた。 */
        data object SettleNoCourses : Step

        /** 理由付きで失敗を確定する。 */
        data class Fail(val reason: ClassMobileAttendanceDomExtractor.ErrorCode?) : Step

        /** まだ確定しない。次のポーリングへ。 */
        data object KeepWaiting : Step
    }

    /**
     * 1 ステップ分の判定。
     *
     * 重要: 入口メニューとモバイル出席ページは同じ `Pky50102.xhtml` なので、
     * `onMobilePage` だけでは「もう出席ページだ」と決められない。
     * 検証が通っていない間は、まず入口リンク（[entry]）の結果を優先する。
     */
    fun decideStep(
        verified: Boolean,
        verification: ClassMobileAttendanceDomExtractor.ErrorCode?,
        onMobilePage: Boolean,
        entry: Entry,
        noCoursesSettled: Boolean,
        notReadySettled: Boolean,
        /** この document で既に入口リンクを押したか（遷移待ちの間は失敗を確定しない）。 */
        entryAlreadyPressed: Boolean = false,
    ): Step = when {
        verified -> Step.Capture
        // 押した直後の遷移待ち。JSF の反映が遅くても 4 秒で失敗にしない。
        entry == Entry.ENTER || entry == Entry.OPENED -> Step.WaitNavigation
        entry == Entry.OPENING -> Step.WaitToggle
        entryAlreadyPressed -> Step.KeepWaiting
        verification == ClassMobileAttendanceDomExtractor.ErrorCode.INVALID_RESULT ||
            verification == ClassMobileAttendanceDomExtractor.ErrorCode.SCRIPT_FAILED ->
            if (onMobilePage) Step.Fail(verification) else Step.KeepWaiting
        verification == ClassMobileAttendanceDomExtractor.ErrorCode.NO_COURSES && onMobilePage ->
            if (noCoursesSettled) Step.SettleNoCourses else Step.KeepWaiting
        onMobilePage -> if (notReadySettled) Step.Fail(verification) else Step.KeepWaiting
        else -> Step.KeepWaiting
    }
}
