/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.convx.music.R
import com.convx.music.WelcomeActivity

/**
 * Launcher icon aliases; one is enabled at a time and the selection is mirrored in DataStore.
 * [previewRes] is the foreground layer shown over [previewBgRes] in the picker.
 */
enum class AppIcon(
    val id: String,
    val alias: String,
    @DrawableRes val previewRes: Int,
    @ColorRes val previewBgRes: Int,
    @StringRes val labelRes: Int,
) {
    WHITE_PATTERN(
        "white_pattern",
        ".LauncherWhitePattern",
        R.drawable.ic_ncm_fg_black,
        R.color.ic_launcher_bg_white,
        R.string.app_icon_white_pattern,
    ),
    BLACK_PATTERN(
        "black_pattern",
        ".LauncherBlackPattern",
        R.drawable.ic_ncm_fg_white,
        R.color.ic_launcher_bg_black,
        R.string.app_icon_black_pattern,
    ),
    BLACK_DISC(
        "black_disc",
        ".LauncherBlackDisc",
        R.drawable.ic_ncm_fg_disc,
        R.color.ic_launcher_bg_black,
        R.string.app_icon_black_disc,
    ),
    ;

    companion object {
        val DEFAULT = WHITE_PATTERN

        fun fromId(id: String?): AppIcon = entries.firstOrNull { it.id == id } ?: DEFAULT

        /** Enables the new alias before disabling the old one, keeping a launcher entry active. */
        fun apply(context: Context, icon: AppIcon) {
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                componentFor(context, icon),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            for (otherIcon in entries) {
                if (otherIcon == icon) continue
                pm.setComponentEnabledSetting(
                    componentFor(context, otherIcon),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }

        /** Aliases resolve against the namespace, which can differ from applicationId in debug builds. */
        private fun componentFor(context: Context, icon: AppIcon): ComponentName {
            val namespace = WelcomeActivity::class.java.name.substringBeforeLast('.')
            return ComponentName(context.packageName, namespace + icon.alias)
        }
    }
}
