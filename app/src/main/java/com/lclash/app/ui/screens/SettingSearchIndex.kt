package com.lclash.app.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.lclash.app.ui.PinyinSearch
import com.lclash.app.ui.Strings
import java.util.Locale

/**
 * One searchable entry in the Tools screen: either a settings page shortcut
 * (anchor == null) or a concrete setting row that can be scrolled to and
 * highlighted after navigating to its page.
 */
internal data class SettingSearchEntry(
    val key: String,
    val group: String,
    val page: String,
    val anchor: String?,
    val titleKey: String?,
    val literalTitle: String?,
    val pageTitleKey: String,
    val icon: ImageVector,
    val keywords: List<String> = emptyList(),
) {
    fun title(strings: Strings): String =
        literalTitle ?: titleKey?.let { strings[it] }.orEmpty()

    fun pageTitle(strings: Strings): String = strings[pageTitleKey]

    /** Route understood by LclashApp; anchored routes use `page#anchor`. */
    fun route(): String = if (anchor != null) "$page#$anchor" else page

    private val searchableAnchor: String by lazy {
        (anchor ?: page)
            .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .replace('.', ' ')
            .lowercase(Locale.ROOT)
    }

    /**
     * Returns 3 for a title match, 2 for a keyword/id match, 1 for a
     * description/subtitle-only match, or null when any query token is absent.
     */
    fun matchScore(strings: Strings, rawQuery: String): Int? {
        val tokens = rawQuery.trim().lowercase(Locale.ROOT)
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val title = title(strings).lowercase(Locale.ROOT)
        val extra = buildString {
            append(strings[pageTitleKey])
            append(' ')
            append(searchableAnchor)
            for (keyword in keywords) {
                append(' ')
                append(strings[keyword])
            }
        }.lowercase(Locale.ROOT)
        val combined = "$title $extra"
        val titleInitials = PinyinSearch.initials(title)
        val extraInitials = PinyinSearch.initials(extra)
        fun matchesToken(text: String, initials: String, token: String) =
            text.contains(token) || initials.contains(token)
        if (tokens.any { !combined.contains(it) && !titleInitials.contains(it) && !extraInitials.contains(it) }) return null
        return when {
            tokens.all { matchesToken(title, titleInitials, it) } -> 3
            tokens.all { matchesToken(extra, extraInitials, it) } -> 2
            else -> 1
        }
    }
}

internal const val SETTING_GROUP_MORE = "tools.more"
internal const val SETTING_GROUP_SETTINGS = "settings.title"
internal const val SETTING_GROUP_ABOUT = "settings.about"

internal val moreTools = listOf("connections", "settings.geo")
internal val toolMenus = linkedMapOf(
    "settings.application" to emptyList(),
    "settings.general" to emptyList(),
    "settings.backup" to emptyList(),
    "access" to emptyList(),
    "settings.network" to listOf("dns"),
    "settings.core" to listOf("providers", "rules", "scripts"),
    "settings.advanced" to listOf("logs"),
)

internal val toolPages by lazy { SETTING_SEARCH_ENTRIES.filter { it.anchor == null }.associateBy { it.page } }

internal val SETTING_SEARCH_ENTRIES: List<SettingSearchEntry> by lazy {
    val entries = mutableListOf<SettingSearchEntry>()
    fun page(group: String, route: String, titleKey: String, icon: ImageVector, vararg keywords: String) {
        entries += SettingSearchEntry(
            key = "page:$route", group = group, page = route, anchor = null,
            titleKey = titleKey, literalTitle = null, pageTitleKey = titleKey,
            icon = icon, keywords = keywords.toList(),
        )
    }
    fun item(group: String, route: String, pageTitleKey: String, anchor: String, titleKey: String, icon: ImageVector, vararg keywords: String) {
        entries += SettingSearchEntry(
            key = "item:$anchor", group = group, page = route, anchor = anchor,
            titleKey = titleKey, literalTitle = null, pageTitleKey = pageTitleKey,
            icon = icon, keywords = keywords.toList(),
        )
    }
    fun literalItem(group: String, route: String, pageTitleKey: String, anchor: String, title: String, icon: ImageVector, vararg keywords: String) {
        entries += SettingSearchEntry(
            key = "item:$anchor", group = group, page = route, anchor = anchor,
            titleKey = null, literalTitle = title, pageTitleKey = pageTitleKey,
            icon = icon, keywords = keywords.toList(),
        )
    }

    // ------------------------------------------------------------ More
    page(SETTING_GROUP_MORE, "connections", "connections.title", Icons.Rounded.Lan,
        "tab.connections", "dash.quickConnections", "connection", "active connections")
    page(SETTING_GROUP_MORE, "settings.geo", "settings.geo", Icons.Rounded.Public,
        "geo", "geosite", "geoip", "mmdb", "asn", "geo resources")
    item(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.autoUpdate", "geo.autoUpdate", Icons.Rounded.Public,
        "自动更新", "geo", "auto update")
    item(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.mirrorPreset", "geo.mirrorPreset", Icons.Rounded.Public,
        "geo.mirrorPresetDesc", "下载地址", "镜像", "mirror")
    item(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.autoUpdateInterval", "geo.autoUpdateInterval", Icons.Rounded.Public,
        "间隔", "小时", "interval")
    item(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.geodataLoader", "geo.geodataLoader", Icons.Rounded.Public,
        "geo.geodataLoaderDesc", "内存", "low memory")
    item(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.updateAll", "geo.updateAll", Icons.Rounded.Public,
        "全部更新", "update all")
    literalItem(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.resource.MMDB", "MMDB", Icons.Rounded.Public,
        "geo", "GEOIP.metadb", "资源")
    literalItem(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.resource.ASN", "ASN", Icons.Rounded.Public,
        "geo", "ASN.mmdb", "资源")
    literalItem(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.resource.GEOIP", "GEOIP", Icons.Rounded.Public,
        "geo", "GEOIP.dat", "资源")
    literalItem(SETTING_GROUP_MORE, "settings.geo", "settings.geo", "geo.resource.GEOSITE", "GEOSITE", Icons.Rounded.Public,
        "geo", "GEOSITE.dat", "资源")
    page(SETTING_GROUP_MORE, "logs", "settings.logs", Icons.Rounded.ReceiptLong,
        "log", "logs", "logcat")
    page(SETTING_GROUP_MORE, "providers", "settings.providers", Icons.Rounded.CloudDownload,
        "provider", "proxy-providers", "rule-providers")

    // ------------------------------------------------------------ Settings
    page(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", Icons.Rounded.AppSettingsAlt,
        "settings.applicationDesc", "app", "application")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.widget", "settings.widget", Icons.Rounded.Widgets,
        "settings.widgetHint", "桌面", "小部件", "widget")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.autoRun", "settings.autoRun", Icons.Rounded.AppSettingsAlt,
        "settings.autoRunDesc", "自启动", "开机自启")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.silentLaunch", "settings.silentLaunch", Icons.Rounded.AppSettingsAlt,
        "settings.silentLaunchDesc", "静默启动")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.exclude", "settings.exclude", Icons.Rounded.AppSettingsAlt,
        "settings.excludeDesc", "排除应用", "分应用")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.lightMode", "settings.lightMode", Icons.Rounded.AppSettingsAlt,
        "settings.lightModeDesc", "省电", "后台")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.lightModeDelay", "settings.lightModeDelay", Icons.Rounded.AppSettingsAlt,
        "settings.lightModeDesc", "延迟", "分钟")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.tabAnimation", "settings.tabAnimation", Icons.Rounded.AppSettingsAlt,
        "settings.tabAnimationDesc", "动画")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.autoCloseConnections", "settings.autoCloseConnections", Icons.Rounded.AppSettingsAlt,
        "settings.autoCloseConnectionsDesc", "关闭连接")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.logcat", "settings.logcat", Icons.Rounded.AppSettingsAlt,
        "settings.logcatDesc", "日志", "logcat")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.onlyStatisticsProxy", "settings.onlyStatisticsProxy", Icons.Rounded.AppSettingsAlt,
        "settings.onlyStatisticsProxyDesc", "流量统计")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.crashlytics", "settings.crashlytics", Icons.Rounded.AppSettingsAlt,
        "settings.crashlyticsDesc", "错误", "崩溃")
    item(SETTING_GROUP_SETTINGS, "settings.application", "settings.application", "app.autoCheckUpdate", "settings.autoCheckUpdate", Icons.Rounded.AppSettingsAlt,
        "settings.autoCheckUpdateDesc", "更新")

    page(SETTING_GROUP_SETTINGS, "settings.general", "settings.general", Icons.Rounded.Palette,
        "appearance", "外观", "主题", "语言")
    item(SETTING_GROUP_SETTINGS, "settings.general", "settings.general", "general.theme", "settings.theme", Icons.Rounded.Palette,
        "settings.themeSystem", "settings.themeLight", "settings.themeDark", "深色", "浅色", "dark", "light")
    item(SETTING_GROUP_SETTINGS, "settings.general", "settings.general", "general.palette", "settings.palette", Icons.Rounded.Palette,
        "palette", "theme", "color", "配色", "主题", "经典蓝", "石墨灰", "翡翠绿", "鸢尾紫", "玫瑰粉", "琥珀金")
    item(SETTING_GROUP_SETTINGS, "settings.general", "settings.general", "general.language", "settings.language", Icons.Rounded.Palette,
        "settings.langSystem", "settings.langZh", "settings.langEn", "中文", "English")
    item(SETTING_GROUP_SETTINGS, "settings.general", "settings.general", "general.fontScale", "settings.fontScale", Icons.Rounded.FormatSize,
        "settings.fontScaleHint", "字体", "文字", "缩放", "大小", "font", "text", "scale")

    page(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", Icons.Rounded.Backup,
        "backup", "restore", "webdav", "备份", "恢复")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.localBackupSave", "settings.localBackupSave", Icons.Rounded.Backup,
        "本机备份", "保存", "backup")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.localBackupRestore", "settings.localBackupRestore", Icons.Rounded.Backup,
        "本机备份", "恢复", "restore")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.localBackup", "settings.localBackup", Icons.Rounded.Backup,
        "导出备份", "zip", "export")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.localRestore", "settings.localRestore", Icons.Rounded.Backup,
        "从备份文件恢复", "zip", "import")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.undoRestore", "settings.undoRestore", Icons.Rounded.Backup,
        "撤销", "undo")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.webdavProfiles", "settings.webdavProfiles", Icons.Rounded.Backup,
        "webdav", "备份位置")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.addWebdav", "settings.addWebdav", Icons.Rounded.Backup,
        "webdav", "添加", "add")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.backupWebdav", "settings.backupWebdav", Icons.Rounded.Backup,
        "webdav", "备份")
    item(SETTING_GROUP_SETTINGS, "settings.backup", "settings.backup", "backup.restoreWebdav", "settings.restoreWebdav", Icons.Rounded.Backup,
        "webdav", "恢复")

    page(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", Icons.Rounded.Apps,
        "settings.accessControlHint", "access control", "access", "应用", "分应用")
    item(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", "access.enable", "access.enable", Icons.Rounded.Apps,
        "access.enableDesc", "开关")
    item(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", "access.mode", "access.mode", Icons.Rounded.Apps,
        "access.acceptSelected", "access.rejectSelected", "access.whitelist", "access.blacklist", "白名单", "黑名单")
    item(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", "access.sort", "access.sort", Icons.Rounded.Apps,
        "access.sortDefault", "access.sortName", "access.sortTime", "排序")
    item(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", "access.systemApp", "access.systemApp", Icons.Rounded.Apps,
        "access.systemAppDesc", "系统应用")
    item(SETTING_GROUP_SETTINGS, "access", "settings.accessControl", "access.noNetworkApp", "access.noNetworkApp", Icons.Rounded.Apps,
        "access.noNetworkAppDesc", "无网络应用")

    page(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", Icons.Rounded.Tune,
        "core", "核心")
    item(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", "core.userAgent", "settings.customUserAgent", Icons.Rounded.Tune,
        "user agent", "ua", "settings.uaDefault", "settings.uaCustom", "订阅")
    item(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", "core.logLevel", "settings.logLevel", Icons.Rounded.Tune,
        "debug", "info", "warning", "error", "silent", "日志等级")
    item(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", "core.unifiedDelay", "settings.unifiedDelay", Icons.Rounded.Tune,
        "settings.unifiedDelayHint", "测速", "统一延迟")
    item(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", "core.tcpConcurrent", "settings.tcpConcurrent", Icons.Rounded.Tune,
        "settings.tcpConcurrentHint", "并发", "tcp")
    item(SETTING_GROUP_SETTINGS, "settings.core", "settings.core", "core.customHosts", "settings.customHosts", Icons.Rounded.Tune,
        "settings.customHostsHint", "settings.customHostsNone", "hosts", "域名")

    page(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", Icons.Rounded.VpnKey,
        "network", "vpn", "网络", "外部控制", "网页面板")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.mixedPort", "settings.mixedPort", Icons.Rounded.VpnKey,
        "port", "mixed port", "端口", "代理端口")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.externalControllerPort", "settings.externalControllerPort", Icons.Rounded.VpnKey,
        "port", "controller port", "外部控制端口", "9090", "端口")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.externalController", "settings.externalController", Icons.Rounded.VpnKey,
        "settings.externalControllerDesc", "external controller", "api", "在线端口", "外部控制", "9090")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.controllerSecret", "settings.controllerSecret", Icons.Rounded.VpnKey,
        "secret", "token", "密钥", "外部控制")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.dashboardPanel", "settings.dashboardPanel", Icons.Rounded.VpnKey,
        "settings.dashboardPanelHint", "panel", "zashboard", "metacubexd", "yacd", "网页面板", "面板")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.allowLan", "settings.allowLan", Icons.Rounded.VpnKey,
        "settings.allowLanHint", "lan", "局域网")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.ipv6", "settings.ipv6", Icons.Rounded.VpnKey,
        "ipv6", "IPv6")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.systemProxy", "settings.systemProxy", Icons.Rounded.VpnKey,
        "settings.systemProxyHint", "http proxy", "系统代理")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.allowBypass", "settings.allowBypass", Icons.Rounded.VpnKey,
        "bypass", "绕过")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.bypassDomain", "settings.bypassDomain", Icons.Rounded.VpnKey,
        "settings.bypassDomainHint", "绕过域名", "网段", "bypass")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.dnsHijacking", "settings.dnsHijacking", Icons.Rounded.VpnKey,
        "dns", "劫持", "hijack")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.stack", "settings.stack", Icons.Rounded.VpnKey,
        "settings.stackMixed", "settings.stackSystem", "settings.stackGvisor", "tun", "gvisor", "栈")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.onlyStatisticsProxy", "settings.onlyStatisticsProxy", Icons.Rounded.VpnKey,
        "settings.onlyStatisticsProxyDesc", "流量统计")
    item(SETTING_GROUP_SETTINGS, "settings.network", "settings.network", "net.testUrl", "settings.testUrl", Icons.Rounded.VpnKey,
        "测速地址", "延迟测试", "speed test", "url")

    page(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", Icons.Rounded.Dns,
        "dns", "nameserver", "DNS 设置", "覆写")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.override", "dns.override", Icons.Rounded.Dns,
        "dns.overrideHint", "覆写 DNS")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.enable", "dns.enable", Icons.Rounded.Dns,
        "dns.enableHint", "启用 DNS")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.ipv6", "dns.ipv6", Icons.Rounded.Dns,
        "ipv6", "DNS IPv6")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.preferH3", "dns.preferH3", Icons.Rounded.Dns,
        "h3", "doh", "http/3")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.useHosts", "dns.useHosts", Icons.Rounded.Dns,
        "hosts", "使用配置中的 Hosts")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.useSystemHosts", "dns.useSystemHosts", Icons.Rounded.Dns,
        "system hosts", "使用系统 Hosts")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.respectRules", "dns.respectRules", Icons.Rounded.Dns,
        "dns.respectRulesHint", "遵循规则")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.mode", "dns.mode", Icons.Rounded.Dns,
        "dns.modeFakeIp", "dns.modeRedirHost", "fake-ip", "redir-host", "DNS 模式")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.fakeIpRange", "dns.fakeIpRange", Icons.Rounded.Dns,
        "fake ip", "地址段", "198.18")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.nameserver", "dns.nameserver", Icons.Rounded.Dns,
        "dns.nameserverHint", "默认 Nameserver")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.defaultNameserver", "dns.defaultNameserver", Icons.Rounded.Dns,
        "DoH", "DoT", "默认 Nameserver")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.fallback", "dns.fallback", Icons.Rounded.Dns,
        "fallback")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.proxyServerNameserver", "dns.proxyServerNameserver", Icons.Rounded.Dns,
        "proxy-server-nameserver", "代理节点域名解析")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.fakeIpFilter", "dns.fakeIpFilter", Icons.Rounded.Dns,
        "fake-ip-filter", "过滤列表")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.appendSystemDns", "dns.appendSystemDns", Icons.Rounded.Dns,
        "dns.appendSystemDnsHint", "追加系统 DNS", "system://")
    item(SETTING_GROUP_SETTINGS, "dns", "settings.dnsSettings", "dns.apply", "dns.apply", Icons.Rounded.Dns,
        "应用并重载核心", "重载")

    page(SETTING_GROUP_SETTINGS, "rules", "settings.rules", Icons.Rounded.Rule,
        "rules", "规则覆写", "规则")
    page(SETTING_GROUP_SETTINGS, "scripts", "settings.scripts", Icons.Rounded.Code,
        "scripts", "脚本覆写", "javascript", "js", "脚本")

    page(SETTING_GROUP_SETTINGS, "settings.advanced", "settings.advanced", Icons.Rounded.Settings,
        "advanced", "高级")
    item(SETTING_GROUP_SETTINGS, "settings.advanced", "settings.advanced", "advanced.reloadCore", "settings.reloadCore", Icons.Rounded.Settings,
        "settings.reloadCoreHint", "重载核心", "reload")

    page(SETTING_GROUP_ABOUT, "settings.about", "settings.about", Icons.Rounded.Info,
        "about", "关于", "version", "github", "更新")
    item(SETTING_GROUP_ABOUT, "settings.about", "settings.about", "about.version", "settings.version", Icons.Rounded.Info,
        "版本", "version")
    item(SETTING_GROUP_ABOUT, "settings.about", "settings.about", "about.coreArch", "settings.coreArch", Icons.Rounded.Info,
        "mihomo", "arm64", "架构", "arch")

    entries
}
