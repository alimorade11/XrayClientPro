package com.myname.xrayclient.ui

/** Bilingual UI strings (Persian default, English optional). RTL is applied in MainActivity. */
data class Strings(val fa: Boolean) {
    private fun t(faText: String, enText: String) = if (fa) faText else enText
    val appName = "Xray Client Pro"
    val home = t("خانه", "Home"); val configs = t("کانفیگ‌ها", "Configs")
    val logs = t("لاگ", "Logs"); val settings = t("تنظیمات", "Settings")
    val connect = t("اتصال", "Connect"); val disconnect = t("قطع اتصال", "Disconnect")
    val connecting = t("در حال اتصال...", "Connecting...")
    val connected = t("متصل", "Connected"); val disconnected = t("قطع", "Disconnected")
    val noServer = t("سروری انتخاب نشده", "No server selected")
    val ping = t("پینگ", "Ping"); val download = t("دانلود", "Download")
    val upload = t("آپلود", "Upload"); val timer = t("زمان اتصال", "Connection time")
    val addConfig = t("افزودن کانفیگ", "Add config")
    val importClipboard = t("وارد کردن از کلیپ‌بورد", "Import from clipboard")
    val importFile = t("وارد کردن از فایل", "Import from file")
    val scanQr = t("اسکن QR", "Scan QR")
    val pasteLink = t("لینک کانفیگ را بچسبانید", "Paste config link")
    val add = t("افزودن", "Add"); val cancel = t("لغو", "Cancel")
    val edit = t("ویرایش", "Edit"); val delete = t("حذف", "Delete")
    val duplicate = t("تکثیر", "Duplicate"); val share = t("اشتراک‌گذاری", "Share")
    val pingAll = t("تست پینگ همه", "Ping all")
    val name = t("نام", "Name"); val save = t("ذخیره", "Save")
    val subscription = t("لینک اشتراک (Subscription)", "Subscription URL")
    val updateSubscription = t("به‌روزرسانی اشتراک", "Update subscription")
    val copy = t("کپی", "Copy"); val clear = t("پاک کردن", "Clear")
    val routing = t("مسیریابی", "Routing"); val global = t("سراسری", "Global")
    val bypass = t("دور زدن شبکه داخلی", "Bypass LAN")
    val dns = t("DNS", "DNS"); val mux = "Mux"; val fragment = "Fragment"
    val core = t("هسته", "Core"); val allowInsecure = "Allow Insecure"
    val theme = t("تم", "Theme"); val dark = t("تیره", "Dark"); val light = t("روشن", "Light")
    val system = t("سیستم", "System"); val language = t("زبان", "Language")
    val killSwitch = t("Kill Switch", "Kill Switch")
    val autoReconnect = t("اتصال مجدد خودکار", "Auto-reconnect")
    val splitTunneling = t("برنامه‌های بدون VPN (Split Tunneling)", "Split tunneling (bypass apps)")
    val selected = t("انتخاب‌شده", "Selected")
    val imported = t("کانفیگ وارد شد", "config(s) imported")
    val importFailed = t("کانفیگ معتبری پیدا نشد", "No valid config found")
    val username = t("نام کاربری", "Username")
    val password = t("رمز عبور", "Password")
    val updateServers = t("به‌روزرسانی سرور آمریکا", "Update US servers")
    val updatingServers = t("در حال پیدا کردن سرور...", "Finding servers...")
    val updateAvailable = t("آپدیت جدید آمده", "Update available")
    val updateDownloadInstall = t("دانلود و نصب", "Download & install")
    val later = t("بعداً", "Later")
    val downloading = t("در حال دانلود...", "Downloading...")
    val openvpnAuth = t("ورود OpenVPN", "OpenVPN login")
}
