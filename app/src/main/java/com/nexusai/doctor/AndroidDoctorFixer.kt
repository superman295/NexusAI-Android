package com.nexusai.doctor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.nexusai.i18n.tr

/** Executes only guided fixes that Android actually allows: opening the relevant official screen/page for explicit user action. */
class AndroidDoctorFixer(private val context: Context?) {
    fun available(report: DoctorReport): List<DoctorFixPlan> = DoctorFixPlanner.availableFor(report)

    fun planFor(fixId: String, report: DoctorReport): DoctorFixPlan? =
        available(report).firstOrNull { it.id == fixId }

    fun describe(plan: DoctorFixPlan): String = "${plan.id}: ${plan.title}\n${plan.summary}"

    fun apply(plan: DoctorFixPlan): String {
        val ctx = context ?: throw IllegalStateException("Android context unavailable")
        when (plan.id) {
            DoctorFixPlanner.OPEN_NOTIFICATION_SETTINGS -> startSettings(ctx, notificationSettingsIntent(ctx))
            DoctorFixPlanner.OPEN_ACCESSIBILITY_SETTINGS -> startSettings(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            DoctorFixPlanner.OPEN_BATTERY_SETTINGS -> startSettings(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            DoctorFixPlanner.OPEN_WIRELESS_SETTINGS -> startSettings(ctx, Intent(Settings.ACTION_WIRELESS_SETTINGS))
            DoctorFixPlanner.OPEN_TERMUX_APP -> {
                val intent = ctx.packageManager.getLaunchIntentForPackage("com.termux")
                    ?: throw IllegalStateException("Termux is not installed or has no launcher activity")
                startDirect(ctx, intent)
            }
            DoctorFixPlanner.OPEN_TERMUX_DOWNLOAD -> startDirect(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/termux/termux-app/releases")))
            else -> throw IllegalArgumentException("unknown doctor fix ${plan.id}")
        }
        return tr(
            "Guided fix opened: ${plan.titleEn}. Complete the user-controlled step in the opened screen, then run NEXUS Doctor again.",
            "Guided fix opened: ${plan.titleEn}. Complete the user-controlled step in the opened screen, then run NEXUS Doctor again.",
            "Correção guiada aberta: ${plan.titlePt}. Conclua a etapa controlada pelo usuário na tela aberta e execute o NEXUS Doctor novamente.",
        )
    }

    private fun notificationSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)

    private fun startSettings(ctx: Context, preferred: Intent) {
        try {
            startDirect(ctx, preferred)
        } catch (_: ActivityNotFoundException) {
            startDirect(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        }
    }

    private fun startDirect(ctx: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }
}
