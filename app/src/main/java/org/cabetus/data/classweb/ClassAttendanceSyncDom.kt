package org.cabetus.data.classweb

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.text.Normalizer

/**
 * 「全科目の出欠を更新」でだけ使う、年度・学期／ページ送り／正式科目コードの同期用 DOM。
 *
 * [ClassAcademicContextDomExtractor] は実年度・学期の読み取りに厳密すぎて、
 * 一覧ページのわずかなレイアウト差（`.mainContent` の複数、`Pky50102.xhtml` などの
 * JSF 遷移 URL、ページ送りの rows-per-page `<select>`）で必ず失敗していた。
 * このオブジェクトは**同期専用**に、次の方針で読み取りをやり直す。
 *
 * - ホストは `https://class.admin.tus.ac.jp` の完全一致だけを要求する。
 *   **パスは問わない**（JSF の forward や `Pky50102.xhtml` を許可する）。
 *   一覧・詳細の DOM 自体は [ClassAttendanceListDomExtractor] /
 *   [ClassAttendanceDetailDomExtractor] が別途検証する。
 * - `.mainContent` が複数ある場合は、`ul[id$=_list]` か `.attendanceInfo` を含む
 *   可視の `.mainContent` を一意に選ぶ。0 件・曖昧なときだけ失敗する。
 * - 年度・学期は `<select>` の**選択中の値だけ**を読み、`^(年)年度 (前期|後期)$` に
 *   一致する選択だけを候補にする（ページ送りの rows-per-page `<select>` は無視する）。
 *   隠された native `<select>`（PrimeFaces `ui-selectonemenu` / jQuery Mobile `ui-select`）
 *   は、同じ親の中で表示文字が完全一致する可視要素が 1 つだけのときだけ受け付ける。
 *   どの `<select>` も一致しない場合は、可視テキストノードの同形式だけへフォールバックする。
 * - ページ送りは**詳細テーブルが表示されていないときだけ**確認する。`next`/`prev` が
 *   両方無効・ページリンク 1 件・`1/1` の単一ページは「全件表示済み」として許可し、
 *   次ページが実在するときだけ `PAGINATION_ACTIVE` を返す。
 * - 正式科目コードは `div.ui-outputpanel` の直接テキストノードを優先し、詳細ページで
 *   空のときだけ可視の子 span / 可視テキストへ広げる。
 *
 * 入力欄・hidden・Cookie・localStorage / sessionStorage・全 option の値・フォーム値は読まない。
 * `addJavascriptInterface` も使わない（`evaluateJavascript` に固定文字列を渡すだけ）。
 */
object ClassAttendanceSyncDom {

    const val TARGET_HOST: String = "class.admin.tus.ac.jp"

    /** 1 回の同期で辿るページ数の上限。無制限ループを作らない。 */
    const val MAX_PAGES: Int = 20

    private const val MIN_YEAR = 2000
    private const val MAX_YEAR = 2100

    /** 実機で確認できた学期の表示文字だけを受け付ける。 */
    private val TERM_LABELS: List<String> = listOf("前期", "後期")

    private val COURSE_CODE = Regex("(?<![A-Za-z0-9])[A-Z0-9]{7}(?![A-Za-z0-9])")
    private val ACADEMIC = Regex("^(\\d{4})\\s*年度\\s*(前期|後期)$")

    /** 同期で確定した年度・学期と、その画面で確認できた正式科目コード。 */
    data class Context(val year: Int, val term: String, val codes: List<String>)

    /** 失敗理由。`userMessage` をそのまま画面へ出す（推測で丸めない）。 */
    enum class ErrorCode(val jsCode: String, val userMessage: String) {
        UNEXPECTED_PAGE(
            "UNEXPECTED_PAGE",
            "CLASS（https://class.admin.tus.ac.jp）の画面を表示してから再試行してください。",
        ),
        PAGE_NOT_VISIBLE(
            "PAGE_NOT_VISIBLE",
            "対象の画面が表示状態ではありません。画面を前面に表示してから再試行してください。",
        ),
        MAIN_CONTENT_NOT_FOUND(
            "MAIN_CONTENT_NOT_FOUND",
            "出欠一覧の表示領域（.mainContent）が見つかりません。画面を確認してください。",
        ),
        MAIN_CONTENT_AMBIGUOUS(
            "MAIN_CONTENT_AMBIGUOUS",
            "出欠一覧の表示領域（.mainContent）を一意に確認できません。取り込みません。",
        ),
        MAIN_CONTENT_NOT_VISIBLE(
            "MAIN_CONTENT_NOT_VISIBLE",
            "出欠一覧の表示領域が画面に表示されていません。表示してから再試行してください。",
        ),
        ACADEMIC_CONTEXT_NOT_FOUND(
            "ACADEMIC_CONTEXT_NOT_FOUND",
            "年度・学期を画面から確認できません。CLASS の出欠一覧を開き直してください。",
        ),
        ACADEMIC_CONTEXT_AMBIGUOUS(
            "ACADEMIC_CONTEXT_AMBIGUOUS",
            "年度・学期の候補が複数あるため確定できません。取り込みません。",
        ),
        PAGINATION_ACTIVE(
            "PAGINATION_ACTIVE",
            "一覧がページ送りされています。「全件表示」に切り替えるか、ページを順に読み取ります。",
        ),
        SCRIPT_FAILED(
            "SCRIPT_FAILED",
            "年度・学期の読み取りに失敗しました。ページを再読み込みしてから再試行してください。",
        ),
        INVALID_RESULT(
            "INVALID_RESULT",
            "年度・学期の読み取り結果を確認できませんでした。ページを再読み込みしてから再試行してください。",
        ),
        ;

        companion object {
            fun fromJsCode(code: String?): ErrorCode =
                entries.firstOrNull { it.jsCode == code } ?: INVALID_RESULT
        }
    }

    /**
     * [SCRIPT] の検証結果。
     *
     * [context] は成功時だけ入る。[paginationContext] は「年度・学期は確定したが
     * ページ送りが残っている」場合の確定値で、呼び出し側は複数ページ巡回に使える。
     */
    data class ParseResult(
        val context: Context?,
        val errorCode: String?,
        val errorMessage: String?,
        val paginationContext: Context? = null,
        val warnings: List<String> = emptyList(),
    ) {
        val isSuccess: Boolean get() = context != null && errorCode == null

        val isPaginationActive: Boolean
            get() = errorCode == ErrorCode.PAGINATION_ACTIVE.jsCode

        /** 画面へ出す理由。必ず日本語の具体的な文言になる。 */
        val message: String get() = errorMessage ?: ErrorCode.INVALID_RESULT.userMessage
    }

    /** [EXPAND_ALL_SCRIPT] / [NEXT_PAGE_SCRIPT] の実行結果。 */
    enum class Action(val jsValue: String) {
        CLICKED("clicked"),
        SELECTED("selected"),
        NONE("none"),
        UNEXPECTED_PAGE("UNEXPECTED_PAGE"),
        UNKNOWN("unknown"),
        ;

        companion object {
            fun fromValue(value: String?): Action =
                entries.firstOrNull { it.jsValue == value } ?: UNKNOWN
        }
    }

    /**
     * 一覧ラベルから正式な科目コード（7 桁英数字）を 1 つだけ取り出す。
     * 全角英数字は NFKC で正規化してから照合する。
     */
    fun courseCode(label: String): String? {
        val normalized = Normalizer.normalize(label, Normalizer.Form.NFKC)
        return COURSE_CODE.findAll(normalized).map { it.value }.toList().singleOrNull()
    }

    /**
     * 年度・学期・ページ送り・科目コードを 1 回で検証する固定スクリプト。
     * 成功時は `{ok:true, context:{...}, codes:[...]}` を返す。
     */
    val SCRIPT: String = """
        (function () {
          'use strict';
          var HOST = '$TARGET_HOST';
          var MAX_SCAN = 800;

          function normalize(text) {
            return String(text == null ? '' : text)
              .replace(/[\uFF10-\uFF19]/g, function (ch) {
                return String.fromCharCode(ch.charCodeAt(0) - 0xFEE0);
              })
              .replace(/\u3000/g, ' ')
              .replace(/\s+/g, ' ')
              .trim();
          }

          function fail(code, extra) {
            var payload = { ok: false, error: code };
            if (extra) {
              for (var key in extra) { payload[key] = extra[key]; }
            }
            return JSON.stringify(payload);
          }

          function isVisible(element) {
            if (!element || !element.getClientRects) return false;
            if (element.getClientRects().length === 0) return false;
            var style = window.getComputedStyle ? window.getComputedStyle(element) : null;
            if (style && (style.display === 'none' ||
                style.visibility !== 'visible' ||
                style.opacity === '0')) {
              return false;
            }
            return true;
          }

          function isListUl(ul) {
            var id = ul && ul.id ? String(ul.id) : '';
            return id.length > 5 && id.slice(-5) === '_list';
          }

          function containsVisibleList(root) {
            if (!root || !root.querySelectorAll) return false;
            var lists = root.querySelectorAll('ul');
            for (var i = 0; i < lists.length; i++) {
              if (isListUl(lists[i]) && isVisible(lists[i])) return true;
            }
            return false;
          }

          function containsVisibleDetail(root) {
            if (!root || !root.querySelectorAll) return false;
            var details = root.querySelectorAll('.attendanceInfo');
            for (var i = 0; i < details.length; i++) {
              if (isVisible(details[i])) return true;
            }
            return false;
          }

          // .mainContent が複数ある場合は、一覧・詳細を含む可視の 1 つだけを選ぶ。
          function pickRoot(nodes) {
            var visible = [];
            for (var i = 0; i < nodes.length; i++) {
              if (isVisible(nodes[i])) visible.push(nodes[i]);
            }
            var pool = visible.length > 0 ? visible : Array.prototype.slice.call(nodes);
            if (pool.length === 1) return pool[0];

            var withDetail = [];
            var withList = [];
            for (var j = 0; j < pool.length; j++) {
              if (containsVisibleDetail(pool[j])) withDetail.push(pool[j]);
              if (containsVisibleList(pool[j])) withList.push(pool[j]);
            }
            if (withDetail.length === 1) return withDetail[0];
            if (withList.length === 1) return withList[0];
            if (withDetail.length === 0 && withList.length === 0) return null;
            return null;
          }

          function detailVisible(root) {
            var details = root.querySelectorAll('.attendanceInfo');
            for (var i = 0; i < details.length; i++) {
              if (isVisible(details[i])) return true;
            }
            return false;
          }

          // 年度・学期の表示形式だけを受け付ける。
          function academicOf(value) {
            var text = normalize(value);
            if (!text) return null;
            var match = text.match(/(\d{4})\s*年度\s*(前期|後期)/);
            if (!match || match.index !== 0 || match[0].length !== text.length) return null;
            var year = parseInt(match[1], 10);
            if (!(year >= 2000 && year <= 2100)) return null;
            return { year: year, term: match[2] };
          }

          // native select の選択中の値だけを読む（全 option は走査しない）。
          function selectedTextOf(select) {
            var option = null;
            if (select.selectedOptions && select.selectedOptions.length === 1) {
              option = select.selectedOptions[0];
            } else if (select.options && typeof select.selectedIndex === 'number' &&
                select.selectedIndex >= 0 && select.selectedIndex < select.options.length) {
              option = select.options[select.selectedIndex];
            }
            return option ? normalize(option.textContent) : null;
          }

          function hasMatchingChild(element, text) {
            var children = element.children || [];
            for (var i = 0; i < children.length; i++) {
              if (normalize(children[i].textContent) === text) return true;
            }
            return false;
          }

          // 隠された native select は、同じ親の中で完全一致する可視要素が 1 つだけなら受け付ける。
          function hasUniqueVisibleLabel(select, text) {
            var container = null;
            if (select.closest) {
              container = select.closest('.ui-selectonemenu, .ui-select, .ui-field-contain');
            }
            if (!container) container = select.parentElement;
            if (!container) return false;
            var nodes = container.querySelectorAll('*');
            var matches = 0;
            for (var i = 0; i < nodes.length; i++) {
              var element = nodes[i];
              var tag = element.tagName ? element.tagName.toLowerCase() : '';
              if (tag === 'script' || tag === 'style' || tag === 'input' ||
                  tag === 'select' || tag === 'option' || tag === 'textarea') {
                continue;
              }
              if (!isVisible(element)) continue;
              if (normalize(element.textContent) !== text) continue;
              if (hasMatchingChild(element, text)) continue;
              matches++;
            }
            return matches === 1;
          }

          // <select> が読めないときだけ、可視テキストの同形式へフォールバックする。
          function scanAcademicText(root) {
            var nodes = root.querySelectorAll('*');
            var match = null;
            var scanned = 0;
            for (var i = 0; i < nodes.length && scanned < MAX_SCAN; i++) {
              var element = nodes[i];
              var tag = element.tagName ? element.tagName.toLowerCase() : '';
              if (tag === 'table' || tag === 'script' || tag === 'style' || tag === 'input' ||
                  tag === 'select' || tag === 'option' || tag === 'textarea') {
                continue;
              }
              scanned++;
              if (!isVisible(element)) continue;
              var text = normalize(element.textContent);
              var parsed = academicOf(text);
              if (!parsed) continue;
              if (hasMatchingChild(element, text)) continue;
              if (match === null) {
                match = parsed;
              } else if (match.year !== parsed.year || match.term !== parsed.term) {
                return 'AMBIGUOUS';
              }
            }
            return match;
          }

          function isEnabled(element) {
            if (!element) return false;
            if (element.classList && element.classList.contains('ui-state-disabled')) return false;
            if (element.hasAttribute && element.hasAttribute('disabled')) return false;
            return isVisible(element);
          }

          // ページ送りが「まだ続きがある」状態か。単一ページは許可する。
          function currentIndicatesMore(pager) {
            var current = pager.querySelector('.ui-paginator-current');
            if (!current) return false;
            var text = normalize(current.textContent);
            if (!text) return false;
            var pages = text.match(/(\d+)\s*\/\s*(\d+)/);
            if (pages) return parseInt(pages[2], 10) > 1;
            var slice = text.match(/(\d+)\s*[-\u301C\uFF5E]\s*(\d+)\s*\/\s*(\d+)/);
            if (slice) return parseInt(slice[3], 10) > parseInt(slice[2], 10);
            var total = text.match(/(\d+)\s*件中/);
            if (total) {
              var shown = text.match(/(\d+)\s*[-\u301C\uFF5E]\s*(\d+)\s*件/);
              var shownCount = shown ? (parseInt(shown[2], 10) - parseInt(shown[1], 10) + 1) : 0;
              return parseInt(total[1], 10) > shownCount;
            }
            return false;
          }

          function pagerActive(root) {
            var pagers = root.querySelectorAll(
              '.ui-paginator, [data-role="pagination"], .ui-datalist-paginator'
            );
            for (var i = 0; i < pagers.length; i++) {
              var pager = pagers[i];
              if (!isVisible(pager)) continue;
              if (isEnabled(pager.querySelector('.ui-paginator-next'))) return true;
              if (isEnabled(pager.querySelector('.ui-paginator-prev'))) return true;
              if (pager.querySelectorAll('.ui-paginator-page').length > 1) return true;
              if (currentIndicatesMore(pager)) return true;
            }
            return false;
          }

          // 正式科目コード。まず div.ui-outputpanel の直接テキストノードだけを見る。
          function collectCodes(root, withFallback) {
            var codes = [];
            var seen = {};
            function add(text) {
              // 後読みは使わない（古い WebView でも動くよう、前後の文字を自前で確認する）。
              var pattern = /[A-Z0-9]{7}/g;
              var source = normalize(text);
              var match;
              while ((match = pattern.exec(source)) !== null) {
                var start = match.index;
                var end = start + match[0].length;
                var before = start > 0 ? source.charAt(start - 1) : '';
                var after = end < source.length ? source.charAt(end) : '';
                if (/[A-Za-z0-9]/.test(before) || /[A-Za-z0-9]/.test(after)) continue;
                if (seen[match[0]]) continue;
                seen[match[0]] = true;
                codes.push(match[0]);
              }
            }
            var panels = root.querySelectorAll('div.ui-outputpanel');
            for (var i = 0; i < panels.length; i++) {
              var panel = panels[i];
              if (!isVisible(panel)) continue;
              var direct = '';
              for (var j = 0; j < panel.childNodes.length; j++) {
                if (panel.childNodes[j].nodeType === 3) {
                  direct += ' ' + panel.childNodes[j].textContent;
                }
              }
              add(direct);
            }
            if (!withFallback || codes.length > 0) return codes;

            for (var p = 0; p < panels.length; p++) {
              if (!isVisible(panels[p])) continue;
              var spans = panels[p].querySelectorAll('span, label, div');
              for (var s = 0; s < spans.length; s++) {
                if (isVisible(spans[s])) add(spans[s].textContent);
              }
            }
            // ui-outputpanel 配下で見つかったら、ページ全体の走査はしない。
            if (codes.length > 0) return codes;

            var nodes = root.querySelectorAll('*');
            var scanned = 0;
            for (var n = 0; n < nodes.length && scanned < MAX_SCAN; n++) {
              var element = nodes[n];
              var tag = element.tagName ? element.tagName.toLowerCase() : '';
              if (tag === 'table' || tag === 'script' || tag === 'style' || tag === 'input' ||
                  tag === 'select' || tag === 'option' || tag === 'textarea') {
                continue;
              }
              scanned++;
              if (!isVisible(element)) continue;
              add(element.textContent);
            }
            return codes;
          }

          try {
            if (window.location.protocol !== 'https:' ||
                window.location.hostname !== HOST) {
              return fail('UNEXPECTED_PAGE');
            }
            if (document.visibilityState && document.visibilityState !== 'visible') {
              return fail('PAGE_NOT_VISIBLE');
            }

            // パスは問わない（JSF forward / Pky50102 などを許可する）。
            var roots = document.querySelectorAll('.mainContent');
            if (!roots || roots.length === 0) return fail('MAIN_CONTENT_NOT_FOUND');
            var root = pickRoot(roots);
            if (!root) return fail('MAIN_CONTENT_AMBIGUOUS');
            if (!isVisible(root)) return fail('MAIN_CONTENT_NOT_VISIBLE');

            var selects = root.querySelectorAll('select');
            var found = [];
            for (var i = 0; i < selects.length; i++) {
              var text = selectedTextOf(selects[i]);
              var parsed = academicOf(text);
              // ページ送りの rows-per-page など、形式の違う選択は候補にしない。
              if (!parsed) continue;
              if (!isVisible(selects[i]) && !hasUniqueVisibleLabel(selects[i], text)) continue;
              found.push(parsed);
            }

            var context = null;
            if (found.length > 0) {
              for (var f = 0; f < found.length; f++) {
                if (context === null) {
                  context = found[f];
                } else if (context.year !== found[f].year || context.term !== found[f].term) {
                  return fail('ACADEMIC_CONTEXT_AMBIGUOUS');
                }
              }
            } else {
              context = scanAcademicText(root);
              if (context === 'AMBIGUOUS') return fail('ACADEMIC_CONTEXT_AMBIGUOUS');
            }
            if (!context) return fail('ACADEMIC_CONTEXT_NOT_FOUND');

            var detailShown = detailVisible(root);
            var codes = collectCodes(root, detailShown);
            var resolved = {
              year: context.year,
              term: context.term,
              selectedText: context.year + '年度 ' + context.term
            };

            // 詳細テーブルが表示されているときは、ページ送りを要求しない。
            if (!detailShown && pagerActive(root)) {
              return fail('PAGINATION_ACTIVE', { context: resolved, codes: codes });
            }

            return JSON.stringify({
              ok: true,
              error: null,
              context: resolved,
              codes: codes,
              warnings: []
            });
          } catch (error) {
            return fail('SCRIPT_FAILED');
          }
        })();
    """.trimIndent()

    /**
     * 「全件表示」へ切り替える固定スクリプト。戻り値は `"clicked"` / `"selected"` / `"none"`。
     * 一覧の行を開く・出欠を登録する操作はしない。
     */
    val EXPAND_ALL_SCRIPT: String = """
        (function () {
          'use strict';
          var HOST = '$TARGET_HOST';

          function normalize(text) {
            return String(text == null ? '' : text)
              .replace(/[\uFF10-\uFF19]/g, function (ch) {
                return String.fromCharCode(ch.charCodeAt(0) - 0xFEE0);
              })
              .replace(/\u3000/g, ' ')
              .replace(/\s+/g, ' ')
              .trim();
          }

          function isVisible(element) {
            if (!element || !element.getClientRects) return false;
            if (element.getClientRects().length === 0) return false;
            var style = window.getComputedStyle ? window.getComputedStyle(element) : null;
            if (style && (style.display === 'none' ||
                style.visibility !== 'visible' ||
                style.opacity === '0')) {
              return false;
            }
            return true;
          }

          function isListUl(ul) {
            var id = ul && ul.id ? String(ul.id) : '';
            return id.length > 5 && id.slice(-5) === '_list';
          }

          function pickRoot() {
            var nodes = document.querySelectorAll('.mainContent');
            if (!nodes || nodes.length === 0) return null;
            var visible = [];
            for (var i = 0; i < nodes.length; i++) {
              if (isVisible(nodes[i])) visible.push(nodes[i]);
            }
            var pool = visible.length > 0 ? visible : Array.prototype.slice.call(nodes);
            if (pool.length === 1) return pool[0];
            var withList = [];
            for (var j = 0; j < pool.length; j++) {
              var lists = pool[j].querySelectorAll('ul');
              for (var k = 0; k < lists.length; k++) {
                if (isListUl(lists[k]) && isVisible(lists[k])) { withList.push(pool[j]); break; }
              }
            }
            return withList.length === 1 ? withList[0] : null;
          }

          function fireChange(select) {
            var event = document.createEvent ? document.createEvent('HTMLEvents') : null;
            if (event && event.initEvent) {
              event.initEvent('change', true, false);
              select.dispatchEvent(event);
            } else if (typeof Event === 'function') {
              select.dispatchEvent(new Event('change', { bubbles: true }));
            }
          }

          try {
            if (window.location.protocol !== 'https:' ||
                window.location.hostname !== HOST) {
              return 'UNEXPECTED_PAGE';
            }
            var root = pickRoot();
            if (!root) return 'none';

            // 1) 「全件表示」の可視リンク／ボタンを文字で探す。
            var clickables = root.querySelectorAll('a, button');
            for (var i = 0; i < clickables.length; i++) {
              var element = clickables[i];
              if (!isVisible(element)) continue;
              var text = normalize(element.textContent);
              if (text === '全件' || text.indexOf('全件表示') === 0) {
                element.click();
                return 'clicked';
              }
            }

            // 2) ページ送りの rows-per-page <select> を「全件」または最大値へ切り替える。
            var pagers = root.querySelectorAll(
              '.ui-paginator, .ui-datalist-paginator, [data-role="pagination"]'
            );
            for (var p = 0; p < pagers.length; p++) {
              var selects = pagers[p].querySelectorAll('select');
              for (var s = 0; s < selects.length; s++) {
                var select = selects[s];
                if (!isVisible(select)) continue;
                var options = select.options || [];
                var selected = select.selectedIndex >= 0 ? select.selectedIndex : 0;
                var bestIndex = -1;
                var bestValue = -1;
                for (var o = 0; o < options.length; o++) {
                  var label = normalize(options[o].textContent);
                  var raw = options[o].getAttribute('value');
                  if (/全件|all|\*/i.test(label)) {
                    bestIndex = o;
                    bestValue = Number.MAX_SAFE_INTEGER;
                    break;
                  }
                  var numeric = parseInt(raw == null ? label : raw, 10);
                  if (!isNaN(numeric) && numeric > bestValue) {
                    bestValue = numeric;
                    bestIndex = o;
                  }
                }
                if (bestIndex >= 0 && bestIndex !== selected) {
                  select.selectedIndex = bestIndex;
                  fireChange(select);
                  return 'selected';
                }
              }
            }
            return 'none';
          } catch (error) {
            return 'none';
          }
        })();
    """.trimIndent()

    /** 次ページへ送る固定スクリプト。戻り値は `"clicked"` / `"none"`。 */
    val NEXT_PAGE_SCRIPT: String = """
        (function () {
          'use strict';
          var HOST = '$TARGET_HOST';

          function isVisible(element) {
            if (!element || !element.getClientRects) return false;
            if (element.getClientRects().length === 0) return false;
            var style = window.getComputedStyle ? window.getComputedStyle(element) : null;
            if (style && (style.display === 'none' ||
                style.visibility !== 'visible' ||
                style.opacity === '0')) {
              return false;
            }
            return true;
          }

          function isEnabled(element) {
            if (!element) return false;
            if (element.classList && element.classList.contains('ui-state-disabled')) return false;
            if (element.hasAttribute && element.hasAttribute('disabled')) return false;
            return isVisible(element);
          }

          try {
            if (window.location.protocol !== 'https:' ||
                window.location.hostname !== HOST) {
              return 'UNEXPECTED_PAGE';
            }
            var roots = document.querySelectorAll('.mainContent');
            if (!roots || roots.length === 0) return 'none';
            for (var r = 0; r < roots.length; r++) {
              var root = roots[r];
              if (!isVisible(root)) continue;
              var next = root.querySelector('.ui-paginator-next');
              if (isEnabled(next)) {
                next.click();
                return 'clicked';
              }
              var pages = root.querySelectorAll('.ui-paginator-page');
              var activeIndex = -1;
              for (var i = 0; i < pages.length; i++) {
                if (pages[i].classList && pages[i].classList.contains('ui-state-active')) {
                  activeIndex = i;
                  break;
                }
              }
              if (activeIndex >= 0 && activeIndex + 1 < pages.length && isEnabled(pages[activeIndex + 1])) {
                pages[activeIndex + 1].click();
                return 'clicked';
              }
            }
            return 'none';
          } catch (error) {
            return 'none';
          }
        })();
    """.trimIndent()

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * [SCRIPT] の生の戻り値を検証する。失敗時も必ず日本語の理由を返す。
     * [parse] は成功時の [Context] だけを返す後方互換 API。
     */
    fun parseResult(raw: String?): ParseResult {
        val invalid = ParseResult(
            context = null,
            errorCode = ErrorCode.INVALID_RESULT.jsCode,
            errorMessage = ErrorCode.INVALID_RESULT.userMessage,
        )
        return runCatching {
            val decoded = decode(raw) ?: return invalid
            val root = json.parseToJsonElement(decoded) as? JsonObject ?: return invalid
            val warnings = root.stringArray("warnings")
            val ok = (root["ok"] as? JsonPrimitive)?.booleanOrNull ?: return invalid
            val errorCode = (root["error"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val codes = (root["codes"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?.mapNotNull { normalizeCode(it) }
                ?.distinct()
                ?: emptyList()
            val parsed = (root["context"] as? JsonObject)?.let { parseContext(it, codes) }

            if (!ok || errorCode != null) {
                val code = ErrorCode.fromJsCode(errorCode)
                // PAGINATION_ACTIVE だけは、確定済みの年度・学期を別枠で返す。
                val paged = if (code == ErrorCode.PAGINATION_ACTIVE) parsed else null
                return ParseResult(null, code.jsCode, code.userMessage, paged, warnings)
            }
            if (parsed == null) return ParseResult(null, invalid.errorCode, invalid.errorMessage, null, warnings)
            ParseResult(parsed, null, null, null, warnings)
        }.getOrElse { invalid }
    }

    /** 成功時の年度・学期だけを返す後方互換 API。 */
    fun parse(raw: String?): Context? = parseResult(raw).context

    /** [EXPAND_ALL_SCRIPT] / [NEXT_PAGE_SCRIPT] の戻り値を解釈する。 */
    fun parseAction(raw: String?): Action {
        val text = raw?.trim().orEmpty()
        // evaluateJavascript が何も返さない・null を返す場合は「操作なし」として扱う。
        if (text.isEmpty() || text == "null") return Action.NONE
        val value = runCatching {
            val element = json.parseToJsonElement(text)
            if (element is JsonPrimitive && element.isString) element.content else text.removeSurrounding("\"")
        }.getOrDefault(text.removeSurrounding("\""))
        return Action.fromValue(value.trim())
    }

    /**
     * ページ送りが「まだ続きがある」かの判定（JS の `currentIndicatesMore` と同じ規則）。
     * 単一ページ（next/prev 無効・ページ 1 件・`1/1`）は `false` を返す。
     */
    fun evaluatePaginator(
        nextEnabled: Boolean,
        prevEnabled: Boolean,
        pageLinks: Int,
        currentText: String?,
    ): Boolean {
        if (nextEnabled || prevEnabled) return true
        if (pageLinks > 1) return true
        val text = normalize(currentText)
        if (text.isEmpty()) return false
        // 「1-10/25」のような部分表示は、単純な「1/25」より先に判定する。
        Regex("(\\d+)\\s*[-〜~]\\s*(\\d+)\\s*/\\s*(\\d+)").find(text)?.let { match ->
            return match.groupValues[3].toInt() > match.groupValues[2].toInt()
        }
        Regex("(\\d+)\\s*/\\s*(\\d+)").find(text)?.let { match ->
            return match.groupValues[2].toInt() > 1
        }
        val total = Regex("(\\d+)\\s*件中").find(text)?.groupValues?.get(1)?.toIntOrNull()
        if (total != null) {
            val shown = Regex("(\\d+)\\s*[-〜~]\\s*(\\d+)\\s*件").find(text)?.let { match ->
                match.groupValues[2].toInt() - match.groupValues[1].toInt() + 1
            } ?: 0
            return total > shown
        }
        return false
    }

    private fun parseContext(obj: JsonObject, codes: List<String>): Context? {
        val year = (obj["year"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: return null
        if (year !in MIN_YEAR..MAX_YEAR) return null
        val term = (obj["term"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: return null
        if (term !in TERM_LABELS) return null
        val selected = (obj["selectedText"] as? JsonPrimitive)?.contentOrNull
        if (selected != null && compact(selected) != compact("${year}年度 ${term}")) return null
        return Context(year, term, codes)
    }

    private fun normalizeCode(value: String): String? {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
        return COURSE_CODE.findAll(normalized).map { it.value }.toList().singleOrNull()
    }

    private fun normalize(value: String?): String =
        Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKC)
            .replace('\u00a0', ' ')
            .replace('\u3000', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    /** 照合用。全角/半角・空白の違いだけを揃え、文字そのものは変えない。 */
    private fun compact(value: String?): String =
        normalize(value).replace(Regex("\\s+"), "")

    private fun decode(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text == "null") return null
        val element = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        return when (element) {
            is JsonPrimitive -> element.contentOrNull?.takeIf { element.isString }
            is JsonObject -> text
            else -> null
        }
    }

    private fun JsonObject.stringArray(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonPrimitive)?.contentOrNull
                ?.replace('\u00a0', ' ')
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
}
