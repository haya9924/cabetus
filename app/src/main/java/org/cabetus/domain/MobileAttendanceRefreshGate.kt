package org.cabetus.domain

/**
 * モバイル出席の再取得を間引くための純粋な判定。
 *
 * キー（対象コマ+通信種別など）が変わったとき、まだ一度も開始していないとき、
 * 端末の時計が巻き戻ったとき、前回の起点から [intervalMs] 以上経過したときだけ due。
 * 実際に取得を開始した時点で [markStarted] を呼ぶ（busy などで開始できなかった場合は呼ばない）。
 *
 * 間隔の起点を「開始時刻」と「完了時刻」のどちらにするかで挙動が変わるため、
 * 2 つの記録用メソッドを用意している。取得に時間がかかる場合、開始時刻を起点にすると
 * 「取得 60 秒 + 間隔 60 秒」で実質 2 倍の間隔になり、逆に間隔を短く取ると
 * 完了直後にすぐ再取得してブラウザ枠を占有してしまう。呼び出し側が
 * 「取得時間を間隔に含めるか」を選べるようにしてある。
 *
 * 状態は 1 キー分だけ保持する（複数コマを同時に追跡しない）。キーが変わった時点で
 * 以前の記録は無意味になるため、単一保持で十分かつメモリを使わない。
 */
class MobileAttendanceRefreshGate(
    private val intervalMs: Long = 60_000L,
) {
    private var lastKey: String? = null
    private var lastAttemptAt: Long? = null

    /** 既定の [intervalMs] で判定する（既存の呼び出し元向け）。 */
    fun isDue(key: String, nowMs: Long): Boolean = isDue(key, nowMs, intervalMs)

    /**
     * キー・前回の起点・経過時間から due かを判定する。
     *
     * [effectiveIntervalMs] を渡せるのは、コマの進行状態（受付前/受付中/出席完了）によって
     * 望ましい確認間隔が変わるため。状態ごとに定数を用意し、ここでは判定だけを行う。
     */
    fun isDue(key: String, nowMs: Long, effectiveIntervalMs: Long): Boolean {
        if (key != lastKey) return true
        val last = lastAttemptAt ?: return true
        // 時計の巻き戻し（now が前回の起点より前）は経過を判断できないため due にする。
        if (nowMs < last) return true
        return nowMs - last >= effectiveIntervalMs
    }

    /**
     * 取得を**開始**した時点を起点として記録する。
     *
     * 開始時刻を正とする従来の挙動。取得が速く終わる場合はこちらで十分。
     */
    fun markStarted(key: String, nowMs: Long) {
        lastKey = key
        lastAttemptAt = nowMs
    }

    /**
     * 取得が**完了**した時点を次回間隔の起点として記録する。
     *
     * 取得自体に時間がかかる場合、開始時刻を起点にすると「取得時間 + 間隔」が
     * 実際の待ち時間になり、たとえば 60 秒の取得に対して 60 秒の間隔だと
     * 完了直後にすぐ次の取得が始まってしまう。完了時刻を起点にすれば、
     * 少なくとも間隔の分だけは間を空けられ、ブラウザ枠を占有し続けない。
     */
    fun markCompleted(key: String, nowMs: Long) {
        lastKey = key
        lastAttemptAt = nowMs
    }

    /**
     * 記録を消して即時 due に戻す。
     *
     * 認証回復後・手動操作後など、「待ちたくない」ことが確実なときに使う。
     * キーを null に戻すため、次の [isDue] はキー不一致として true になる。
     */
    fun reset() {
        lastKey = null
        lastAttemptAt = null
    }
}
