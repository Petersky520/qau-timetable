package cn.edu.qau.timetable.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.qau.timetable.data.qz.QzEndpoints
import cn.edu.qau.timetable.data.qz.QzEndpoints.Target
import cn.edu.qau.timetable.data.qz.QzJs
import cn.edu.qau.timetable.data.qz.QzJson
import cn.edu.qau.timetable.data.qz.QzPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.json.JSONTokener

private data class SyncRequest(val target: Target, val url: Uri)

private fun isSchoolPage(uri: Uri): Boolean {
    val host = uri.host.orEmpty().lowercase()
    return uri.scheme in listOf("http", "https") && (host == "qau.edu.cn" || host.endsWith(".qau.edu.cn"))
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SyncScreen(
    vm: MainViewModel,
    modifier: Modifier = Modifier,
    initialTarget: Target = Target.TIMETABLE,
) {
    val appSettings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inputCompat = remember(context) {
        context.assets.open("web/login-input-compat.js").bufferedReader().use { it.readText() }
    }
    var target by rememberSaveable { mutableStateOf(initialTarget) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var request by remember { mutableStateOf<SyncRequest?>(null) }
    var pageLoading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var forbidden by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("在教务页面登录后，即可同步所选数据。") }
    var fileStatus by remember { mutableStateOf<String?>(null) }

    fun ingest(payload: QzPayload, selected: Target, fromFile: Boolean = false) {
        importing = true
        vm.ingest(payload) { ok, message ->
            importing = false
            if (fromFile) fileStatus = message
            else status = if (ok) "${selected.label}同步完成 · $message" else message
        }
    }

    fun importPage(view: WebView, selected: Target, pageUrl: String, ifMissing: (() -> Unit)? = null) {
        importing = true
        status = "正在读取${selected.label}…"
        val script = QzJs.EXTRACT_FN + """
            (function() {
                if (document.querySelector('input[type="password"], #pd')) return 'login';
                return window.__qauExtract('${selected.key}', ${ifMissing != null});
            })();
        """.trimIndent()
        view.evaluateJavascript(script) { encoded ->
            if (web !== view) return@evaluateJavascript
            scope.launch {
                val payload = withContext(Dispatchers.Default) {
                    val raw = runCatching { JSONTokener(encoded.orEmpty()).nextValue() as? String }.getOrNull()
                    if (raw == "login") null else QzJson.parse(raw)
                }
                importing = false
                if (web !== view || view.url != pageUrl || pageLoading || failure != null) {
                    status = "网页已切换，请在加载完成后重新同步。"
                } else if (payload == null) {
                    status = "请先登录教务系统，再点同步。"
                } else if (!payload.ok || payload.kind != selected.key) {
                    if (ifMissing != null) ifMissing()
                    else status = "未找到${selected.label}表格。可在网页中手动打开对应页面，再从菜单导入当前页。"
                } else {
                    ingest(payload, selected)
                }
            }
        }
    }

    fun load(url: String) {
        fileStatus = null
        failure = null
        forbidden = false
        pageLoading = true
        web?.loadUrl(url)
    }

    fun sync() {
        fileStatus = null
        val view = web ?: return
        val current = Uri.parse(view.url.orEmpty())
        val saved = when (target) {
            Target.TIMETABLE -> appSettings.kbUrl
            Target.EXAMS -> appSettings.examUrl
            Target.GRADES -> appSettings.gradeUrl
        }
        val configured = Uri.parse(saved).takeIf(::isSchoolPage) ?: Uri.parse(QzEndpoints.defaultUrl(target))
        // 登录后若已跳到 HTTPS，同一教务主机的请求保持 HTTPS 和当前会话。
        val uri = if (current.scheme == "https" && current.host == configured.host) {
            configured.buildUpon().scheme("https").build()
        } else configured
        fun openTarget() {
            request = SyncRequest(target, uri)
            status = "正在打开${target.label}页面…"
            load(uri.toString())
        }
        when {
            isSchoolPage(current) && current.host == uri.host && current.path == uri.path -> importPage(view, target, current.toString())
            target == Target.TIMETABLE && isSchoolPage(current) ->
                importPage(view, target, current.toString(), ::openTarget)
            else -> openTarget()
        }
    }

    LaunchedEffect(pageLoading, request) {
        if (pageLoading) {
            delay(25_000)
            web?.stopLoading()
            request = null
            pageLoading = false
            failure = "教务页面加载超时，请重试。"
        }
    }

    LaunchedEffect(importing) {
        if (importing) {
            delay(25_000)
            status = "同步用时较长，请等待当前导入完成。"
        }
    }

    Column(modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    isFocusableInTouchMode = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                            if (web !== view) return
                            pageLoading = true
                            fileStatus = null
                            failure = null
                            forbidden = false
                        }

                        override fun onPageCommitVisible(view: WebView, url: String) {
                            if (web === view && isSchoolPage(Uri.parse(url))) {
                                view.evaluateJavascript(inputCompat, null)
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            if (web !== view || view.url != url || failure != null) return
                            pageLoading = false
                            val location = Uri.parse(url)
                            if (isSchoolPage(location)) view.evaluateJavascript(inputCompat, null)
                            val pending = request ?: return
                            request = null
                            if (isSchoolPage(location) &&
                                location.host.equals(pending.url.host, ignoreCase = true) &&
                                location.path == pending.url.path
                            ) {
                                importPage(view, pending.target, url)
                            } else {
                                status = "请确认已登录教务系统，再同步${pending.target.label}。"
                            }
                        }

                        private fun pageError(code: Int? = null) {
                            request = null
                            pageLoading = false
                            forbidden = code == 403
                            failure = when (code) {
                                403 -> "教务系统拒绝访问（403）。请连接校园网或使用学校授权的校外访问服务后重试。"
                                401 -> "登录已失效，请返回教务首页重新登录。"
                                null -> "教务页面加载失败，请检查网络后重试。"
                                else -> "教务页面加载失败（HTTP $code），请稍后重试。"
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (web === view && request.isForMainFrame) pageError()
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: WebResourceResponse,
                        ) {
                            if (web === view && request.isForMainFrame) pageError(errorResponse.statusCode)
                        }
                    }
                    web = this
                    loadUrl(QzEndpoints.HOME)
                }
            },
            onRelease = { view ->
                web = null
                view.stopLoading()
                view.destroy()
            },
        )
        // 保留固定高度，加载状态改变时不逐帧重排 WebView。
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (pageLoading || importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Target.entries.forEachIndexed { index, item ->
                        SegmentedButton(
                            selected = target == item,
                            onClick = {
                                fileStatus = null
                                target = item
                                status = "在教务页面登录后，即可同步所选数据。"
                            },
                            enabled = request == null && !importing,
                            shape = SegmentedButtonDefaults.itemShape(index, Target.entries.size),
                            label = { Text(item.label) },
                        )
                    }
                }
                Text(
                    fileStatus ?: failure ?: status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (forbidden) load(QzEndpoints.HOME)
                            else if (failure != null) load(web?.url?.takeIf(String::isNotBlank) ?: QzEndpoints.HOME)
                            else sync()
                        },
                        enabled = web != null && !pageLoading && !importing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Sync, null, Modifier.padding(end = 8.dp))
                        Text(when {
                            forbidden -> "重试教务首页"
                            failure != null -> "重新加载"
                            else -> "同步${target.label}"
                        })
                    }
                    if (target == Target.TIMETABLE) {
                        SavedTimetableButton(enabled = !importing && request == null) {
                            ingest(it, Target.TIMETABLE, fromFile = true)
                        }
                    }
                    Column {
                        IconButton(onClick = { menu = true }, enabled = !importing && !pageLoading) {
                            Icon(Icons.Filled.MoreVert, "更多同步选项")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val current = web?.url
                            DropdownMenuItem(
                                text = { Text("导入当前网页") },
                                enabled = current != null && failure == null && isSchoolPage(Uri.parse(current)),
                                onClick = {
                                    menu = false
                                    val view = web
                                    val url = view?.url
                                    if (view != null && url != null && isSchoolPage(Uri.parse(url))) {
                                        importPage(view, target, url)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("返回教务首页") },
                                onClick = {
                                    menu = false
                                    status = "在教务页面登录后，即可同步所选数据。"
                                    load(QzEndpoints.HOME)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
