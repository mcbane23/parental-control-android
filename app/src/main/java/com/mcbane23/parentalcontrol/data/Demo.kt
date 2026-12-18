package com.mcbane23.parentalcontrol.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.time.LocalDate

/** Everything the demo shows about one made-up child phone. */
data class DemoChild(
    val member: Member,
    val status: DeviceStatus,
    val apps: List<AppUsage>,
    val rules: ChildRules,
    val location: ChildLocation,
    /** Newest first, like the alerts a real child phone reports. */
    val alerts: List<Alert>,
    val zones: List<Zone> = emptyList(),
    /** Usage per day, oldest first and ending with today. */
    val history: List<DayUsage> = emptyList(),
    /** What arrived on the phone, newest first. */
    val notifications: List<ChildNotification> = emptyList(),
    /** The apps whose notifications a parent switched off. */
    val mutedNotifications: Set<String> = emptySet(),
    /** The content filter's switches and word list. */
    val content: ContentSettings = ContentSettings(),
)

/**
 * A made-up family for looking around the parent screens without a paired child phone.
 * It lives in memory only: nothing here is read from or written to Firebase, and it is
 * built fresh every time the demo starts.
 */
object Demo {
    const val PARENT_UID = "demo-parent"
    private const val OTHER_PARENT_UID = "demo-parent-2"
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** The family home, a zone shared by both children. */
    private val DEMO_HOME = Zone("demo-zone-home", "Home", 51.5145, -0.1760, 150, shared = true)

    val family = Family(id = "demo-family", name = "Demo family", ownerUid = PARENT_UID)

    val parents: List<Member> = listOf(
        Member(PARENT_UID, "You", Role.PARENT, owner = true, fullControl = true),
        Member(OTHER_PARENT_UID, "Alex", Role.PARENT, owner = false, fullControl = false),
    )

    /** The demo parent already gets alerts, and can try the switches. No notification is sent. */
    val push = PushSettings(alerts = true, unreachable = false)

    /**
     * Two children: one phone where everything works, and one with a problem and no rules
     * yet, so both the calm and the warning states of the screens can be seen.
     *
     * @param day today's date as yyyy-MM-dd, as a child phone would report it
     */
    fun children(nowMillis: Long, day: String): List<DemoChild> {
        val miaApps = listOf(
            AppUsage("com.google.android.youtube", "YouTube", 58 * MINUTE),
            AppUsage("com.zhiliaoapp.musically", "TikTok", 45 * MINUTE),
            AppUsage("com.roblox.client", "Roblox", 32 * MINUTE),
            AppUsage("com.whatsapp", "WhatsApp", 12 * MINUTE),
            AppUsage("com.android.chrome", "Chrome", 8 * MINUTE),
            AppUsage("com.instagram.android", "Instagram", 0),
            AppUsage("com.duolingo", "Duolingo", 0),
        )
        val mia = DemoChild(
            member = Member("demo-child-1", "Mia", Role.CHILD, owner = false, fullControl = false),
            status = DeviceStatus(
                lastSeenMillis = nowMillis - 2 * MINUTE,
                day = day,
                usedTodayMs = miaApps.sumOf { it.usedTodayMs },
                usageAccess = true,
                accessibility = true,
                locationAccess = true,
                deviceAdmin = true,
                mobileData = true,
                batteryPercent = 76,
                charging = true,
            ),
            apps = miaApps,
            history = history(day, miaApps),
            rules = ChildRules(
                // Three hours on school days, four at the weekend.
                dailyLimitMinutes = 180,
                dailyLimitByDay = mapOf(6 to 240, 7 to 240),
                groups = listOf(AppGroup("demo-learning", "Learning", limitMinutes = 240)),
                apps = mapOf(
                    "com.google.android.youtube" to AppRule(limitMinutes = 60),
                    "com.zhiliaoapp.musically" to AppRule(limitMinutes = 45),
                    "com.instagram.android" to AppRule(blocked = true),
                    "com.duolingo" to AppRule(group = "demo-learning"),
                    "com.android.chrome" to AppRule(group = "demo-learning"),
                    "com.whatsapp" to AppRule(group = AppGroups.ALWAYS),
                ),
                requireMobileData = true,
                pinSalt = "demo",
                pinHash = "demo",
                pinLength = 4,
                // A parent gave half an hour more of YouTube, for today only.
                extraToday = ExtraTime(day, mapOf(ExtraTime.appKey("com.google.android.youtube") to 30)),
            ),
            location = ChildLocation(
                latitude = 51.5079,
                longitude = -0.1657,
                accuracyMeters = 12f,
                timeMillis = nowMillis - 4 * MINUTE,
                batteryPercent = 76,
            ),
            alerts = listOf(
                Alert(AlertType.TIME_REQUEST, nowMillis - 4 * MINUTE, app = "YouTube"),
                Alert(AlertType.CONTENT_WORD, nowMillis - 12 * MINUTE, app = "Chrome", word = "casino", excerpt = "Play at the best online casino tonight, 100% bonus on your first deposit"),
                Alert(AlertType.ZONE_ENTER, nowMillis - 25 * MINUTE, "Park"),
                Alert(AlertType.ZONE_EXIT, nowMillis - 40 * MINUTE, "School"),
                Alert(AlertType.PIN_USED, nowMillis - 3 * HOUR),
                Alert(AlertType.SETTINGS_BLOCKED, nowMillis - 26 * HOUR),
            ),
            // She is in the park now, and left school a while ago. Home is shared with Leo.
            zones = listOf(
                DEMO_HOME,
                Zone("demo-zone-2", "School", 51.5008, -0.1770, 200),
                Zone("demo-zone-3", "Park", 51.5079, -0.1657, 300),
            ),
            notifications = listOf(
                ChildNotification("com.whatsapp", "WhatsApp", "Emma", "Are you coming to the park after school?", nowMillis - 6 * MINUTE),
                ChildNotification("com.samsung.android.dialer", "Phone", "Grandma", "Incoming call", nowMillis - 11 * MINUTE),
                ChildNotification("com.roblox.client", "Roblox", "Roblox", "Your friend Noah is playing Adopt Me!", nowMillis - 18 * MINUTE),
                ChildNotification("com.whatsapp", "WhatsApp", "Class 5b", "Mrs Clark: Remember your swimming things for tomorrow.", nowMillis - 52 * MINUTE),
                ChildNotification("com.google.android.youtube", "YouTube", "New video", "A channel you follow uploaded: Top 10 Minecraft builds", nowMillis - 2 * HOUR),
                ChildNotification("com.duolingo", "Duolingo", "Time for Spanish", "Five minutes keeps your 12 day streak going.", nowMillis - 4 * HOUR),
                ChildNotification("com.whatsapp", "WhatsApp", "Grandma", "Photo", nowMillis - 23 * HOUR),
                ChildNotification("com.zhiliaoapp.musically", "TikTok", "TikTok", "Someone you may know just posted a video", nowMillis - 27 * HOUR),
            ),
            mutedNotifications = setOf("com.android.chrome"),
        )

        val leoApps = listOf(
            AppUsage("com.supercell.brawlstars", "Brawl Stars", 41 * MINUTE),
            AppUsage("com.google.android.youtube", "YouTube", 27 * MINUTE),
            AppUsage("com.spotify.music", "Spotify", 15 * MINUTE),
            AppUsage("com.android.chrome", "Chrome", 3 * MINUTE),
            AppUsage("com.mojang.minecraftpe", "Minecraft", 0),
        )
        val leo = DemoChild(
            member = Member("demo-child-2", "Leo", Role.CHILD, owner = false, fullControl = false),
            status = DeviceStatus(
                lastSeenMillis = nowMillis - 47 * MINUTE,
                day = day,
                usedTodayMs = leoApps.sumOf { it.usedTodayMs },
                usageAccess = true,
                accessibility = true,
                locationAccess = true,
                deviceAdmin = true,
                mobileData = false,
                batteryPercent = 23,
                charging = false,
            ),
            apps = leoApps,
            history = history(day, leoApps),
            rules = ChildRules(),
            zones = listOf(DEMO_HOME),
            location = ChildLocation(
                latitude = 51.5010,
                longitude = -0.1246,
                accuracyMeters = 35f,
                timeMillis = nowMillis - 47 * MINUTE,
                batteryPercent = 23,
            ),
            alerts = listOf(
                Alert(AlertType.CONTENT_IMAGE, nowMillis - 35 * MINUTE, app = "Telegram", score = 91),
                Alert(AlertType.DATA_OFF, nowMillis - 47 * MINUTE),
                Alert(AlertType.DATA_SWITCH_BLOCKED, nowMillis - 2 * HOUR),
                Alert(AlertType.PIN_WRONG, nowMillis - 5 * HOUR),
                Alert(AlertType.SETTINGS_BLOCKED, nowMillis - 5 * HOUR - 2 * MINUTE),
            ),
            notifications = listOf(
                ChildNotification("com.supercell.brawlstars", "Brawl Stars", "Brawl Stars", "Your free reward is waiting!", nowMillis - 70 * MINUTE),
                ChildNotification("com.spotify.music", "Spotify", "New release", "A new album from an artist you follow is out.", nowMillis - 6 * HOUR),
            ),
        )
        return listOf(mia, leo)
    }

    /**
     * The days before [day] made up from today's [apps], each app a little more or less
     * every day, followed by today itself.
     */
    private fun history(day: String, apps: List<AppUsage>): List<DayUsage> {
        val today = LocalDate.parse(day)
        val earlier = (UsageHistory.KEEP_DAYS - 1 downTo 1).map { back ->
            val used = apps.mapIndexed { index, app ->
                // Between 40% and 150% of today's time, in whole minutes.
                val percent = 40 + (back * 37 + index * 53) % 111
                app.copy(usedTodayMs = app.usedTodayMs * percent / 100 / MINUTE * MINUTE)
            }
            DayUsage(today.minusDays(back.toLong()).toString(), UsageHistory.used(used))
        }
        return earlier + DayUsage(day, UsageHistory.used(apps))
    }

    /** What the home screen shows about the demo children, by uid. */
    fun summaries(children: List<DemoChild>): Map<String, ChildSummary> = children.associate {
        it.member.uid to ChildSummary(it.status, it.location, it.zones, it.alerts, UsageReport(it.status.day, it.apps), it.rules)
    }

    /** What a tap on "Refresh" does in the demo: the same place, a little off, seen just now. */
    fun refreshed(location: ChildLocation, nowMillis: Long): ChildLocation = location.copy(
        latitude = location.latitude + 0.0004,
        longitude = location.longitude + 0.0006,
        timeMillis = nowMillis,
    )

    /** Adds [zone], or replaces the zone with the same id. A new zone gets an id here. */
    fun withZone(zones: List<Zone>, zone: Zone): List<Zone> = when {
        zone.id.isEmpty() -> zones + zone.copy(id = "demo-zone-${(zones.size + 1..zones.size + Zones.MAX_ZONES + 1).first { n -> zones.none { it.id == "demo-zone-$n" } }}")
        zones.any { it.id == zone.id } -> zones.map { if (it.id == zone.id) zone else it }
        else -> zones + zone
    }

    /** Sets the default group's limit with its days of the week, or removes it with null. */
    fun withDailyLimit(rules: ChildRules, limit: WeekLimit?): ChildRules =
        rules.copy(dailyLimitMinutes = limit?.minutes, dailyLimitByDay = limit?.byDay.orEmpty())

    fun withAppRule(rules: ChildRules, packageName: String, rule: AppRule): ChildRules =
        rules.copy(apps = rules.apps + (packageName to rule))

    /** Moves apps to other groups, as package name to new [AppRule.group]. */
    fun withAppGroups(rules: ChildRules, groups: Map<String, String?>): ChildRules = rules.copy(
        apps = rules.apps + groups.map { (pkg, group) -> pkg to (rules.apps[pkg] ?: AppRule()).copy(group = group) },
    )

    /** Adds [group], or replaces the group with the same id. */
    fun withGroup(rules: ChildRules, group: AppGroup): ChildRules =
        rules.copy(groups = AppGroups.sorted(rules.groups.filter { it.id != group.id } + group))

    /** Removes a group and moves its apps back to the default group. */
    fun withoutGroup(rules: ChildRules, groupId: String): ChildRules = rules.copy(
        groups = rules.groups.filter { it.id != groupId },
        apps = rules.apps.mapValues { (_, rule) -> if (rule.group == groupId) rule.copy(group = null) else rule },
    )

    /** Switches the notifications of one app off or on again. */
    fun withMuted(muted: Set<String>, packageName: String, off: Boolean): Set<String> =
        if (off) muted + packageName else muted - packageName

    /** The demo never keeps the PIN that was typed, only whether one counts as set. */
    fun withPin(rules: ChildRules, set: Boolean): ChildRules =
        rules.copy(
            pinSalt = if (set) "demo" else null,
            pinHash = if (set) "demo" else null,
            pinLength = if (set) 4 else null,
        )

    /**
     * A made-up screenshot for the demo: a home screen with a few app tiles. Drawn here
     * because the demo has no child phone to take one.
     */
    fun screenshot(childName: String): Bitmap {
        val width = 540
        val height = 1170
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF3D3A6B.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.color = 0xFF6C63C9.toInt()
        canvas.drawCircle(width * 0.85f, height * 0.18f, 220f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        paint.textSize = 28f
        canvas.drawText("12:41", 28f, 44f, paint)
        paint.textSize = 96f
        canvas.drawText("12:41", 40f, 260f, paint)
        paint.textSize = 30f
        canvas.drawText("$childName's phone (demo)", 44f, 310f, paint)
        val colors = listOf(0xFFEF6C61, 0xFF5DB37E, 0xFF4F8FE8, 0xFFF2B84B, 0xFFA16AE8, 0xFF47B8C9, 0xFFE87FB0, 0xFF8A8F99)
        val tile = 96f
        val gap = (width - 4 * tile) / 5
        colors.forEachIndexed { i, color ->
            val col = i % 4
            val row = i / 4
            val left = gap + col * (tile + gap)
            val top = 760f + row * (tile + 70f)
            paint.color = color.toInt()
            canvas.drawRoundRect(RectF(left, top, left + tile, top + tile), 28f, 28f, paint)
        }
        paint.color = 0x55FFFFFF
        canvas.drawRoundRect(RectF(40f, 1060f, width - 40f, 1124f), 32f, 32f, paint)
        return bitmap
    }
}
