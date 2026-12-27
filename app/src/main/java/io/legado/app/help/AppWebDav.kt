package io.legado.app.help

import android.net.Uri
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.storage.Backup
import io.legado.app.help.storage.BackupRestoreLock
import io.legado.app.help.storage.Restore
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.lib.webdav.WebDavException
import io.legado.app.lib.webdav.WebDavFile
import io.legado.app.model.remote.RemoteBookWebDav
import io.legado.app.utils.AlphanumComparator
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.UrlUtil
import io.legado.app.utils.compress.ZipUtils
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isJson
import io.legado.app.utils.normalizeFileName
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.init.appCtx
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * WebDAV 配置就绪状态（本地配置 + 本次进程的网络初始化结果）。
 *
 * UI 只消费这个状态来开关「拉取/覆盖云端进度」这类入口，
 * 不再直接读一次性的 [AppWebDav.authorization]。
 */
sealed interface WebDavConfigState {
    /** 尚未取得过状态（App 刚启动，[AppWebDav.upConfig] 还没跑）。 */
    data object Idle : WebDavConfigState

    /** 本地没有账号或密码。 */
    data object Unconfigured : WebDavConfigState

    /** 有配置，正在做网络初始化（校验授权 + 建目录）。 */
    data object Preparing : WebDavConfigState

    /** 本次进程内初始化成功，可真正读写云端。 */
    data object Ready : WebDavConfigState

    /** 网络初始化失败（账号密码错、服务不支持 MKCOL、无网络等）。 */
    data class Failed(val message: String?) : WebDavConfigState
}

/**
 * webDav初始化会访问网络,不要放到主线程
 */
object AppWebDav {
    private val backupGateway by lazy { GlobalContext.get().get<BackupSettingsGateway>() }

    private val bookProgressUrl get() = "${rootWebDavUrl}bookProgress/"
    private val exportsWebDavUrl get() = "${rootWebDavUrl}books/"
    private val bgWebDavUrl get() = "${rootWebDavUrl}background/"

    private val configMutex = Mutex()
    private var appliedConfig: AppliedWebDavConfig? = null

    /**
     * 云端配置（本地账号密码）的就绪状态，供 UI 观测。
     *
     * [upConfig] 会访问网络，成功与否不能靠「读一次 [isOk]」来判断：UI 的取值是快照，
     * 初始化晚到或失败时菜单会永远消失。故把状态建模成 flow，由 UI 订阅。
     */
    private val _configState = MutableStateFlow<WebDavConfigState>(WebDavConfigState.Idle)
    val configState: StateFlow<WebDavConfigState> = _configState.asStateFlow()

    @Volatile
    var authorization: Authorization? = null
        private set

    @Volatile
    var defaultBookWebDav: RemoteBookWebDav? = null

    /**
     * 是否已配置 WebDAV 账号（纯本地判断，不触发网络）。
     *
     * 与上游一致：菜单可见性只看「配置了没」，网络校验属于 [upConfig] 的职责。
     * 此前这里返回 `authorization != null`，等于要求本次进程内已经完成过一次
     * 成功的网络初始化 + 目录创建，初始化失败就会让整个进度同步入口永久消失。
     */
    val isConfigured: Boolean
        get() = with(backupGateway.currentSettings) {
            webDavAccount.trim().isNotEmpty() && webDavPassword.isNotEmpty()
        }

    /** 本次进程内初始化是否已成功（能真正读写云端）。 */
    val isOk get() = authorization != null

    val isJianGuoYun get() = WebDavConfigUrl.isJianguoyun(backupGateway.currentSettings.webDavUrl)

    private val rootWebDavUrl: String
        get() = WebDavConfigUrl.buildRoot(
            backupGateway.currentSettings.webDavUrl,
            backupGateway.currentSettings.webDavDir,
        )

    suspend fun upConfig(force: Boolean = false): Boolean {
        return configMutex.withLock {
            val config = AppliedWebDavConfig(
                url = backupGateway.currentSettings.webDavUrl,
                account = backupGateway.currentSettings.webDavAccount,
                password = backupGateway.currentSettings.webDavPassword,
                dir = backupGateway.currentSettings.webDavDir,
            )
            // 配置没变且已经就绪时无需重新网络初始化；若上次强制校验失败导致状态回落，
            // 允许下一次普通调用重试，避免 authorization 被清空后永久卡在 Failed。
            if (!force && appliedConfig == config && _configState.value == WebDavConfigState.Ready) {
                return@withLock true
            }

            if (config.account.isBlank() || config.password.isBlank()) {
                appliedConfig = config
                authorization = null
                defaultBookWebDav = null
                _configState.value = WebDavConfigState.Unconfigured
                return@withLock false
            }

            _configState.value = WebDavConfigState.Preparing
            try {
                val mAuthorization = Authorization(config.account, config.password)
                val baseUrl = WebDavConfigUrl.normalizeBase(config.url)
                checkAuthorization(baseUrl, mAuthorization)
                WebDav(rootWebDavUrl, mAuthorization).ensureAsDir()
                WebDav(bookProgressUrl, mAuthorization).ensureAsDir()
                WebDav(exportsWebDavUrl, mAuthorization).ensureAsDir()
                WebDav(bgWebDavUrl, mAuthorization).ensureAsDir()
                val rootBooksUrl = "${rootWebDavUrl}books/"
                defaultBookWebDav = RemoteBookWebDav(rootBooksUrl, mAuthorization)
                authorization = mAuthorization
                _configState.value = WebDavConfigState.Ready
                appliedConfig = config
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 不再静默：此前异常被吞掉，UI 上表现为进度同步入口无声消失，
                // 甚至目录没建好也把状态标成 Ready。
                authorization = null
                defaultBookWebDav = null
                val message = e.localizedMessage ?: appCtx.getString(R.string.webdav_application_authorization_error)
                _configState.value = WebDavConfigState.Failed(message)
                AppLog.put("webDav初始化失败\n$message", e)
                false
            }
        }
    }

    /** 当前配置初始化失败的原因；供 UI / 仓库层把失败告诉我方调用者。 */
    val failureMessage: String?
        get() = (_configState.value as? WebDavConfigState.Failed)?.message

    /**
     * 进度同步等入口在打开菜单时调用：配置齐备但本次进程尚未初始化成功时补一次。
     *
     * 等价于上游 `onPrepareOptionsMenu` 每次开菜单都重算 `AppWebDav.isOk` 的效果，
     * 但把网络动作留在 IO，UI 只读 [configState]。
     */
    suspend fun ensureConfigured() {
        if (isOk) return
        if (!isConfigured) {
            _configState.value = WebDavConfigState.Unconfigured
            return
        }
        upConfig()
    }

    private data class AppliedWebDavConfig(
        val url: String,
        val account: String,
        val password: String,
        val dir: String,
    )

    @Throws(WebDavException::class)
    private suspend fun checkAuthorization(baseUrl: String, authorization: Authorization) {
        // 校验入口使用服务器根地址而不是「根地址 + 子目录」：
        // 子目录可能还没创建，直接对它做 PROPFIND 会被误判成鉴权失败。
        if (!WebDav(baseUrl, authorization).check()) {
            throw WebDavException(appCtx.getString(R.string.webdav_application_authorization_error))
        }
    }

    @Throws(Exception::class)
    suspend fun getBackupNames(): ArrayList<String> {
        val names = arrayListOf<String>()
        authorization?.let {
            var files = WebDav(rootWebDavUrl, it).listFiles()
            files = files.sortedWith { o1, o2 ->
                AlphanumComparator.compare(o1.displayName, o2.displayName)
            }.reversed()
            files.forEach { webDav ->
                val name = webDav.displayName
                if (name.startsWith("backup")) {
                    names.add(name)
                }
            }
        } ?: throw NoStackTraceException("webDav没有配置")
        return names
    }

    @Throws(WebDavException::class)
    suspend fun restoreWebDav(name: String) {
        authorization?.let {
            val webDav = WebDav(rootWebDavUrl + name, it)
            BackupRestoreLock.withLock {
                webDav.downloadTo(Backup.zipFilePath, true)
                FileUtils.delete(Backup.backupPath)
                ZipUtils.unZipToPath(File(Backup.zipFilePath), Backup.backupPath)
                Restore.restoreUnzipped(Backup.backupPath)
                LocalConfig.lastBackup = System.currentTimeMillis()
            }
        }
    }

    suspend fun hasBackUp(backUpName: String): Boolean {
        authorization?.let {
            val url = "$rootWebDavUrl${backUpName}"
            return WebDav(url, it).exists()
        }
        return false
    }

    suspend fun lastBackUp(): Result<WebDavFile?> {
        return kotlin.runCatching {
            authorization?.let {
                var lastBackupFile: WebDavFile? = null
                WebDav(rootWebDavUrl, it).listFiles().reversed().forEach { webDavFile ->
                    if (webDavFile.displayName.startsWith("backup")) {
                        if (lastBackupFile == null
                            || webDavFile.lastModify > lastBackupFile.lastModify
                        ) {
                            lastBackupFile = webDavFile
                        }
                    }
                }
                lastBackupFile
            }
        }
    }

    suspend fun testWebDav() {
        val settings = backupGateway.currentSettings
        val account = settings.webDavAccount
        val password = settings.webDavPassword
        if (account.isBlank() || password.isBlank()) {
            _configState.value = WebDavConfigState.Unconfigured
            throw WebDavException("账号或密码为空")
        }

        val auth = Authorization(account, password)
        checkAuthorization(WebDavConfigUrl.normalizeBase(settings.webDavUrl), auth)
        // 必须等目录全部建好并确认状态为 Ready，不能把“鉴权通过”当成“可以备份”。
        if (!upConfig(force = true) || _configState.value != WebDavConfigState.Ready) {
            throw WebDavException(failureMessage ?: "WebDAV 初始化失败")
        }
    }



    /**
     * webDav备份
     * @param fileName 备份文件名
     */
    @Throws(Exception::class)
    suspend fun backUpWebDav(fileName: String) {
        if (!NetworkUtils.isAvailable()) {
            throw WebDavException("网络未连接")
        }
        val auth = authorization ?: throw WebDavException("WebDAV 未初始化成功，请先测试 WebDAV 配置")
        val putUrl = "$rootWebDavUrl$fileName"
        WebDav(putUrl, auth).upload(Backup.zipFilePath)
    }

    /**
     * 获取云端所有背景名称
     */
    private suspend fun getAllBgWebDavFiles(): Result<List<WebDavFile>> {
        return kotlin.runCatching {
            if (!NetworkUtils.isAvailable())
                throw NoStackTraceException("网络未连接")
            authorization.let {
                it ?: throw NoStackTraceException("webDav未配置")
                WebDav(bgWebDavUrl, it).listFiles()
            }
        }
    }

    /**
     * 上传背景图片
     */
    suspend fun upBgs(files: Array<File>) {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
        files.forEach {
            if (!bgWebDavFiles.contains(it.name) && it.exists()) {
                WebDav("$bgWebDavUrl${it.name}", authorization)
                    .upload(it)
            }
        }
    }

    /**
     * 下载背景图片
     */
    suspend fun downBgs() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
    }

    @Suppress("unused")
    suspend fun exportWebDav(byteArray: ByteArray, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + fileName
                WebDav(putUrl, it).upload(byteArray, "text/plain")
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun exportWebDav(uri: Uri, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + fileName
                WebDav(putUrl, it).upload(uri, "text/plain")
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun uploadBookProgress(
        book: Book,
        toast: Boolean = false,
        onSuccess: (() -> Unit)? = null
    ) {
        val authorization = authorization ?: return
        if (!backupGateway.currentSettings.syncBookProgress) return
        if (!NetworkUtils.isAvailable()) return
        try {
            val bookProgress = BookProgress(book)
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(book.name, book.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            book.syncTime = System.currentTimeMillis()
            onSuccess?.invoke()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e, toast)
        }
    }

    suspend fun uploadBookProgress(
        bookProgress: BookProgress,
        onSuccess: (() -> Unit)? = null
    ): Boolean {
        try {
            val authorization = authorization ?: return false
            if (!backupGateway.currentSettings.syncBookProgress) return false
            if (!NetworkUtils.isAvailable()) return false
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(bookProgress.name, bookProgress.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            onSuccess?.invoke()
            return true
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e)
            return false
        }
    }

    private fun getProgressUrl(name: String, author: String): String {
        return bookProgressUrl + getProgressFileName(name, author)
    }

    private fun getProgressFileName(name: String, author: String): String {
        return UrlUtil.replaceReservedChar("${name}_${author}".normalizeFileName()) + ".json"
    }

    /**
     * 获取书籍进度
     */
    suspend fun getBookProgress(book: Book): BookProgress? {
        return getBookProgress(book.name, book.author)
    }

    /**
     * 获取书籍进度
     */
    suspend fun getBookProgress(name: String, author: String): BookProgress? {
        val url = getProgressUrl(name, author)
        kotlin.runCatching {
            val authorization = authorization ?: return null
            WebDav(url, authorization).download().let { byteArray ->
                val json = String(byteArray)
                if (json.isJson()) {
                    return GSON.fromJsonObject<BookProgress>(json).getOrNull()

                }



            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("获取书籍进度失败\n${it.localizedMessage}", it)
        }
        return null
    }

    suspend fun downloadAllBookProgress() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bookProgressFiles = WebDav(bookProgressUrl, authorization).listFiles()
        val map = hashMapOf<String, WebDavFile>()
        bookProgressFiles.forEach {
            map[it.displayName] = it
        }
        appDb.bookDao.all.forEach { book ->
            val progressFileName = getProgressFileName(book.name, book.author)
            val webDavFile = map[progressFileName]
            webDavFile ?: return@forEach
            if (webDavFile.lastModify <= book.syncTime) {
                //本地同步时间大于上传时间不用同步
                return@forEach
            }
            getBookProgress(book)?.let { bookProgress ->
                if (bookProgress.durChapterIndex > book.durChapterIndex
                    || (bookProgress.durChapterIndex == book.durChapterIndex
                            && bookProgress.durChapterPos > book.durChapterPos)
                ) {
                    book.durChapterIndex = bookProgress.durChapterIndex
                    book.durChapterPos = bookProgress.durChapterPos
                    book.durChapterTitle = bookProgress.durChapterTitle
                    book.durChapterTime = bookProgress.durChapterTime
                    book.syncTime = System.currentTimeMillis()
                    appDb.bookDao.update(book)
                }
            }
        }
    }

}
