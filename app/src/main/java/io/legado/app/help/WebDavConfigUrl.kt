package io.legado.app.help

import java.net.URI

/**
 * WebDAV 配置地址的统一归一化规则。
 *
 * 坚果云对外提供的 WebDAV 入口固定是 https://dav.jianguoyun.com/dav/ ，
 * 只填域名时部分请求会落到站点根路径并返回 410。这里把「只填域名」的写法
 * 自动补成 /dav/，其它自建 WebDAV 地址只做结尾斜杠和子目录整理。
 */
object WebDavConfigUrl {
    const val DEFAULT_URL = "https://dav.jianguoyun.com/dav/"
    private const val JIANGUOYUN_HOST = "dav.jianguoyun.com"

    /** 归一化服务器地址（不含用户配置的子目录）。 */
    fun normalizeBase(raw: String?): String {
        val input = raw?.trim().orEmpty().ifEmpty { DEFAULT_URL }
        val withSlash = if (input.endsWith("/")) input else "$input/"
        val uri = runCatching { URI(withSlash) }.getOrNull() ?: return withSlash
        val path = uri.rawPath.orEmpty()
        return if (uri.host.equals(JIANGUOYUN_HOST, true) && (path.isEmpty() || path == "/")) {
            "${withSlash}dav/"
        } else {
            withSlash
        }
    }

    /** 归一化子目录：去掉首尾空白与多余的斜杠。 */
    fun normalizeDir(raw: String?): String = raw?.trim().orEmpty().trim('/')

    /** 拼接出实际读写的根目录（服务器地址 + 子目录）。 */
    fun buildRoot(rawBase: String?, rawDir: String?): String {
        val base = normalizeBase(rawBase)
        val dir = normalizeDir(rawDir)
        if (dir.isEmpty()) return base
        // 用户把子目录也写进服务器地址时（如 .../dav/legado/ + 子文件夹 legado），
        // 不再重复拼一层 legado/legado/。
        val basePath = runCatching { URI(base).rawPath }.getOrNull().orEmpty().trimEnd('/')
        if (basePath.endsWith("/$dir")) return base
        return "$base$dir/"
    }

    fun isJianguoyun(rawBase: String?): Boolean {
        val uri = runCatching { URI(normalizeBase(rawBase)) }.getOrNull() ?: return false
        return uri.host.equals(JIANGUOYUN_HOST, true) &&
            uri.rawPath.orEmpty().startsWith("/dav/")
    }
}