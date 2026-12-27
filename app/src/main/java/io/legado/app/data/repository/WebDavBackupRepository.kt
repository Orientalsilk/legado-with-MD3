package io.legado.app.data.repository

import io.legado.app.domain.gateway.WebDavBackupGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.help.AppWebDav
import io.legado.app.help.storage.Backup
import io.legado.app.lib.webdav.WebDavException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.withContext
import splitties.init.appCtx

class WebDavBackupRepository : WebDavBackupGateway {

    override val isJianGuoYun: Boolean
        get() = AppWebDav.isJianGuoYun

    override suspend fun syncConfig() {
        withContext(IO) {
            if (!AppWebDav.isConfigured) {
                throw WebDavException("请先填写 WebDAV 账号和密码")
            }
            if (!AppWebDav.upConfig()) {
                throw WebDavException(AppWebDav.failureMessage ?: "WebDAV 初始化失败")
            }
        }
    }

    override suspend fun test(): Result<Unit> = withContext(IO) {
        try {
            AppWebDav.testWebDav()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun backup() {
        withContext(IO) {
            Backup.backupLocked(appCtx, path = null, mode = "webdav")
        }
    }

    override suspend fun getBackupNames(): List<String> {
        return withContext(IO) {
            AppWebDav.getBackupNames()
        }
    }

    override suspend fun getLatestBackup(): WebDavBackup? {
        return withContext(IO) {
            AppWebDav.lastBackUp().getOrThrow()?.let {
                WebDavBackup(
                    name = it.displayName,
                    lastModify = it.lastModify
                )
            }
        }
    }

    override suspend fun restore(name: String) {
        withContext(IO) {
            AppWebDav.restoreWebDav(name)
        }
    }
}
