package cn.edu.qau.timetable.data.qz

/** 多学期抓取的 JS 调用拼装与 WebView 回调解码（纯 Kotlin，便于 JVM 单测）。 */
object QzTermScript {

    fun buildTermsCall(): String = QzJs.EXTRACT_FN + "\n;window.__qauTerms();\n"

    /**
     * 启动一个学期的后台抓取任务。
     *
     * 为什么不能直接把 `window.__qauFetchTerm(...)`（async Promise）交给 `evaluateJavascript`：
     * Android WebView 的 `evaluateJavascript` **不会等待 Promise resolve**，它会把 Promise
     * 对象直接序列化成 `"{}"` 返回给 Kotlin，导致所有学期都拿到空对象 `{ ok:false }`。
     * 所以这里把 Promise 的结果存进 `window.__qauJobs[jobId]`，再用同步脚本轮询取值。
     */
    fun buildFetchStartCall(jobId: String, specJson: String): String =
        QzJs.EXTRACT_FN + "\n;(function(){" +
            "var k=${quoteString(jobId)};" +
            "window.__qauJobs=window.__qauJobs||{};" +
            "window.__qauJobs[k]=null;" +
            "Promise.resolve(window.__qauFetchTerm($specJson)).then(function(res){" +
            "window.__qauJobs[k]={done:true,value:String(res)};" +
            "},function(err){" +
            "window.__qauJobs[k]={done:true,value:JSON.stringify({ok:false,error:String(err&&err.message||err)})};" +
            "});" +
            "return 'started';" +
            "})();\n"

    /** 轮询任务结果；未完成时返回 JS `null`，完成时返回结果 JSON 字符串并顺手删除槽位。 */
    fun buildJobPollCall(jobId: String): String {
        val key = quoteString(jobId)
        return "(function(){var b=window.__qauJobs||{},j=b[$key];" +
            "if(j&&j.done){try{delete b[$key];}catch(e){}return j.value;}return null;})()"
    }

    /** 把 [fields] 转成 JSON 字面量（手写转义，避免依赖 android.util 或 JVM 单测未 mock 的 org.json）。 */
    fun jsonObject(fields: Map<String, Any?>): String =
        fields.entries.joinToString(prefix = "{", postfix = "}") { (k, v) ->
            "${quoteString(k)}:${jsonValue(v)}"
        }

    private fun jsonValue(v: Any?): String = when (v) {
        null -> "null"
        is String -> quoteString(v)
        is Map<*, *> -> jsonObject(v.entries.associate { it.key.toString() to it.value })
        is List<*> -> v.joinToString(prefix = "[", postfix = "]") { jsonValue(it) }
        is Number, is Boolean -> v.toString()
        else -> quoteString(v.toString())
    }

    fun quoteString(s: String): String = buildString {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                in '\u0000'..'\u001F' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> append(ch)
            }
        }
        append('"')
    }

    /** 解开 `evaluateJavascript` 回调里的 JSON 字符串字面量；若不是字符串字面量则原样返回。 */
    fun unwrapEvalResult(raw: String?): String? {
        val s = raw?.trim() ?: return null
        if (s == "null" || s.isEmpty()) return null
        if (!s.startsWith('"') || !s.endsWith('"') || s.length < 2) return s
        val out = StringBuilder(s.length - 2)
        var i = 1
        val end = s.length - 1
        while (i < end) {
            val c = s[i]
            if (c != '\\') {
                out.append(c)
                i++
                continue
            }
            if (i + 1 >= end) return null
            when (val esc = s[i + 1]) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> {
                    if (i + 5 > end) return null
                    val hex = s.substring(i + 2, i + 6)
                    val code = hex.toIntOrNull(16) ?: return null
                    out.append(code.toChar())
                    i += 4
                }
                else -> out.append(esc)
            }
            i += 2
        }
        return out.toString()
    }
}
